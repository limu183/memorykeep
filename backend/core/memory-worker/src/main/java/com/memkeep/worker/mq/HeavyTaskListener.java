package com.memkeep.worker.mq;

import com.memkeep.app.heavy.HeavyTaskExecutor;
import com.memkeep.app.mq.HeavyTaskMessage;
import org.apache.rocketmq.spring.annotation.ConsumeMode;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

/**
 * GraphRAG consumer (memory-heavy-tasks). Low concurrency (2 threads)
 * to keep long LLM tasks from starving the fast lane.
 */
@Component
@RocketMQMessageListener(topic = "memory-heavy-tasks", consumerGroup = "memory-heavy-consumer",
        consumeMode = ConsumeMode.CONCURRENTLY, consumeThreadNumber = 2)
public class HeavyTaskListener implements RocketMQListener<HeavyTaskMessage> {

    private final HeavyTaskExecutor heavyTaskExecutor;

    public HeavyTaskListener(HeavyTaskExecutor heavyTaskExecutor) {
        this.heavyTaskExecutor = heavyTaskExecutor;
    }

    @Override
    public void onMessage(HeavyTaskMessage message) {
        heavyTaskExecutor.execute(message);
    }
}