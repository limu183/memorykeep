package com.memkeep.app.mq;

import java.util.UUID;

/** 记忆创建事件（事务提交后触发抽取任务投递与索引写入） */
public record MemoryCreatedEvent(UUID memoryId, UUID tenantId, String content) {
}
