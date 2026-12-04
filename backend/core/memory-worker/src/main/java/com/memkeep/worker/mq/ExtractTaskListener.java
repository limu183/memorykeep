package com.memkeep.worker.mq;

import com.memkeep.app.extraction.ExtractionExecutor;
import com.memkeep.app.mq.ExtractionMessage;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

/** 记忆抽取任务消费者（memory-fast-tasks 高频队列） */
@Component
@RocketMQMessageListener(topic = "memory-fast-tasks", consumerGroup = "memory-extract-consumer")
public class ExtractTaskListener implements RocketMQListener<ExtractionMessage> {

    private final ExtractionExecutor extractionExecutor;

    public ExtractTaskListener(ExtractionExecutor extractionExecutor) {
        this.extractionExecutor = extractionExecutor;
    }

    @Override
    public void onMessage(ExtractionMessage message) {
        extractionExecutor.execute(message);
    }
}
