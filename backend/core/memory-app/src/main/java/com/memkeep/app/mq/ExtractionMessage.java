package com.memkeep.app.mq;

import java.util.UUID;

/** 记忆抽取任务消息（memory-fast-tasks Topic 载荷） */
public record ExtractionMessage(UUID memoryId, String content) {
}
