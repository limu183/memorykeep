package com.memkeep.worker.mq;

import com.memkeep.app.reflection.ReflectionService;
import com.memkeep.app.mq.ReflectionTaskMessage;
import org.apache.rocketmq.spring.annotation.ConsumeMode;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

/**
 * Reflection consumer (reflection-tasks). Single thread; idempotent under
 * the Redisson lock inside ReflectionService.
 */
@Component
@RocketMQMessageListener(topic = "reflection-tasks", consumerGroup = "memory-reflection-consumer",
        consumeMode = ConsumeMode.CONCURRENTLY, consumeThreadNumber = 1)
public class ReflectionTaskListener implements RocketMQListener<ReflectionTaskMessage> {

    private final ReflectionService reflectionService;

    public ReflectionTaskListener(ReflectionService reflectionService) {
        this.reflectionService = reflectionService;
    }

    @Override
    public void onMessage(ReflectionTaskMessage message) {
        reflectionService.run();
    }
}