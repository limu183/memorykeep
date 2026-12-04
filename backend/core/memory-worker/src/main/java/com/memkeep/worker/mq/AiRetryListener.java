package com.memkeep.worker.mq;

import com.memkeep.app.extraction.ExtractionExecutor;
import com.memkeep.app.mq.ExtractionMessage;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

/** AI 降级积压重试消费者（ai-retry-tasks 延迟队列） */
@Component
@RocketMQMessageListener(topic = "ai-retry-tasks", consumerGroup = "memory-ai-retry-consumer")
public class AiRetryListener implements RocketMQListener<ExtractionMessage> {

    private final ExtractionExecutor extractionExecutor;

    public AiRetryListener(ExtractionExecutor extractionExecutor) {
        this.extractionExecutor = extractionExecutor;
    }

    @Override
    public void onMessage(ExtractionMessage message) {
        extractionExecutor.execute(message);
    }
}
