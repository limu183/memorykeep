package com.memkeep.app.mq;

import com.memkeep.app.extraction.ExtractionExecutor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.UUID;

/**
 * 抽取任务生产者。
 * 常规路径：RocketMQ memory-fast-tasks（对应 MemKeep 的轻写专用队列设计）；
 * 降级路径：MQ 不可用时本地线程池异步兜底，保证记忆写入主链路不被阻塞。
 * 通过 AFTER_COMMIT 事件触发，避免异步执行早于事务提交导致外键/可见性竞争。
 */
@Service
public class ExtractionProducer {

    private static final Logger log = LoggerFactory.getLogger(ExtractionProducer.class);
    public static final String TOPIC_MEMORY_FAST = "memory-fast-tasks";
    public static final String TOPIC_MEMORY_HEAVY = "memory-heavy-tasks";
    public static final String TOPIC_AI_RETRY = "ai-retry-tasks";
    public static final String TOPIC_REFLECTION = "reflection-tasks";
    /** AI 失败重试延迟级别：4 = 10s */
    private static final int RETRY_DELAY_LEVEL = 4;
    /** 重任务 AI 失败重试延迟级别：6 = 1min */
    private static final int HEAVY_RETRY_DELAY_LEVEL = 6;

    private final RocketMQTemplate rocketMQTemplate;
    private final ExtractionExecutor extractionExecutor;
    private final ThreadPoolTaskExecutor aiExecutor;
    /** 懒加载（@Lazy ObjectProvider）避免与 HeavyTaskExecutor 的循环依赖 */
    private final org.springframework.beans.factory.ObjectProvider<com.memkeep.app.heavy.HeavyTaskExecutor> heavyTaskExecutorProvider;
    /** 本地重试调度器（重试队列不可用时的降级路径） */
    private final java.util.concurrent.ScheduledExecutorService retryScheduler =
            java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "ai-retry-local");
                t.setDaemon(true);
                return t;
            });

    public ExtractionProducer(RocketMQTemplate rocketMQTemplate,
                              ExtractionExecutor extractionExecutor,
                              @Qualifier("aiExecutor") ThreadPoolTaskExecutor aiExecutor,
                              @org.springframework.context.annotation.Lazy
                              org.springframework.beans.factory.ObjectProvider<com.memkeep.app.heavy.HeavyTaskExecutor> heavyTaskExecutorProvider) {
        this.rocketMQTemplate = rocketMQTemplate;
        this.extractionExecutor = extractionExecutor;
        this.aiExecutor = aiExecutor;
        this.heavyTaskExecutorProvider = heavyTaskExecutorProvider;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onMemoryCreated(MemoryCreatedEvent event) {
        submit(event.memoryId(), event.content());
    }

    public void submit(UUID memoryId, String content) {
        ExtractionMessage message = new ExtractionMessage(memoryId, content);
        try {
            // 异步发送：MQ 劣化/故障不耦合到用户写入延迟（回调失败走本地兜底）
            rocketMQTemplate.asyncSend(TOPIC_MEMORY_FAST, message,
                    new org.apache.rocketmq.client.producer.SendCallback() {
                        @Override
                        public void onSuccess(org.apache.rocketmq.client.producer.SendResult sendResult) {
                            log.debug("抽取任务已投递 MQ memoryId={}", memoryId);
                        }

                        @Override
                        public void onException(Throwable e) {
                            log.warn("RocketMQ 异步投递失败，降级为本地异步执行 memoryId={}", memoryId);
                            aiExecutor.execute(() -> extractionExecutor.execute(message));
                        }
                    }, 3000);
        } catch (Exception e) {
            log.warn("RocketMQ 投递异常，降级为本地异步执行 memoryId={}", memoryId);
            aiExecutor.execute(() -> extractionExecutor.execute(message));
        }
    }

    /** AI 服务降级积压：投递 ai-retry-tasks 延迟重试（延迟 10s） */
    public void submitRetry(UUID memoryId, String content) {
        ExtractionMessage message = new ExtractionMessage(memoryId, content);
        try {
            rocketMQTemplate.syncSend(TOPIC_AI_RETRY,
                    org.springframework.messaging.support.MessageBuilder.withPayload(message).build(),
                    3000, RETRY_DELAY_LEVEL);
            log.debug("抽取任务已投递重试队列 memoryId={}", memoryId);
        } catch (Exception e) {
            log.warn("重试队列投递失败，本地延迟重试 memoryId={}", memoryId);
            retryScheduler.schedule(() -> aiExecutor.execute(() -> extractionExecutor.execute(message)),
                    10, java.util.concurrent.TimeUnit.SECONDS);
        }
    }

    /** 重任务投递（memory-heavy-tasks 低并发队列，对应 MemKeep 的重计算队列设计） */
    public void submitHeavy(HeavyTaskMessage message) {
        try {
            rocketMQTemplate.syncSend(TOPIC_MEMORY_HEAVY, message);
            log.debug("重任务已投递 MQ memoryId={} type={}", message.memoryId(), message.taskType());
        } catch (Exception e) {
            log.warn("重任务 MQ 投递失败，本地降级执行 memoryId={}", message.memoryId());
            aiExecutor.execute(() -> heavyTaskExecutorProvider.getObject().execute(message));
        }
    }

    /** 重任务 AI 失败延迟重试（延迟 1min，上限由消费侧控制） */
    public void submitHeavyRetry(HeavyTaskMessage message) {
        try {
            rocketMQTemplate.syncSend(TOPIC_MEMORY_HEAVY,
                    org.springframework.messaging.support.MessageBuilder.withPayload(message).build(),
                    3000, HEAVY_RETRY_DELAY_LEVEL);
            log.debug("重任务已投递延迟重试 memoryId={} retryCount={}", message.memoryId(), message.retryCount());
        } catch (Exception e) {
            log.warn("重任务延迟重试投递失败，放弃本次重试（对账任务兜底）memoryId={}", message.memoryId());
        }
    }

    /** 反思任务投递（reflection-tasks 队列，供异步触发反思引擎） */
    public void submitReflection(UUID tenantId) {
        try {
            rocketMQTemplate.syncSend(TOPIC_REFLECTION, new ReflectionTaskMessage(tenantId));
            log.debug("反思任务已投递 MQ tenantId={}", tenantId);
        } catch (Exception e) {
            log.warn("反思任务投递失败（XXL-Job/本地调度仍可用）tenantId={}", tenantId);
        }
    }
}
