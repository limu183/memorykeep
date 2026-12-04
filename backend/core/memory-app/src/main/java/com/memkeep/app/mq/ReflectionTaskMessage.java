package com.memkeep.app.mq;

import java.util.UUID;

/** 反思任务消息（reflection-tasks 队列） */
public record ReflectionTaskMessage(UUID tenantId) {
}
