package com.memkeep.domain;

public enum ExtractionStatus {
    PENDING,
    RUNNING,
    DONE,
    /** AI 服务不可用，等待重试 */
    RETRY_PENDING,
    FAILED
}
