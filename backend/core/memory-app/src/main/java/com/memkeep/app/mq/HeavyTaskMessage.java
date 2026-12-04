package com.memkeep.app.mq;

import java.util.UUID;

/** 重任务消息（memory-heavy-tasks 低并发队列），taskType：GRAPH_RAG */
public record HeavyTaskMessage(UUID memoryId, UUID tenantId, String taskType, int retryCount) {
    public static final String TYPE_GRAPH_RAG = "GRAPH_RAG";

    public HeavyTaskMessage nextRetry() {
        return new HeavyTaskMessage(memoryId, tenantId, taskType, retryCount + 1);
    }
}
