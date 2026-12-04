package com.memkeep.api.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** 记忆相关 DTO */
public final class MemoryDtos {

    private MemoryDtos() {
    }

    public record MemoryCreateRequest(String content, String source) {
    }

    public record MemoryResponse(UUID id, String content, String summary, String source, String status,
                                 BigDecimal strength, int accessCount, Instant createdAt, Instant updatedAt) {
    }
}
