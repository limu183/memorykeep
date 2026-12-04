package com.memkeep.domain;

public enum MemoryStatus {
    /** 活跃记忆 */
    ACTIVE,
    /** 休眠（低于强度阈值，停止常规检索召回） */
    DORMANT,
    /** 衰减中 */
    DECAYING,
    /** 已清除（软删除） */
    PURGED
}
