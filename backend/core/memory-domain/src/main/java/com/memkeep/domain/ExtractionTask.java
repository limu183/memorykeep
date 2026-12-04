package com.memkeep.domain;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UuidGenerator;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/** LLM 实体抽取任务（异步，Java → Python AI 服务） */
@Entity
@Table(name = "extraction_tasks", uniqueConstraints = @UniqueConstraint(name = "uk_extraction_memory", columnNames = "memory_id"))
public class ExtractionTask {

    @Id
    @UuidGenerator
    private UUID id;

    @Column(name = "memory_id", nullable = false)
    private UUID memoryId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private ExtractionStatus status = ExtractionStatus.PENDING;

    @Column(name = "retry_count", nullable = false)
    private int retryCount = 0;

    /** 抽取结果 JSON（entities + triples + summary） */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private String resultJson;

    @Column(columnDefinition = "text")
    private String error;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    void prePersist() {
        Instant now = Instant.now();
        if (createdAt == null) {
            createdAt = now;
        }
        updatedAt = now;
    }

    @PreUpdate
    void preUpdate() {
        updatedAt = Instant.now();
    }

    public static ExtractionTask pending(UUID memoryId) {
        ExtractionTask t = new ExtractionTask();
        t.memoryId = memoryId;
        t.status = ExtractionStatus.PENDING;
        return t;
    }

    public UUID getId() { return id; }
    public UUID getMemoryId() { return memoryId; }
    public void setMemoryId(UUID memoryId) { this.memoryId = memoryId; }
    public ExtractionStatus getStatus() { return status; }
    public void setStatus(ExtractionStatus status) { this.status = status; }
    public int getRetryCount() { return retryCount; }
    public void setRetryCount(int retryCount) { this.retryCount = retryCount; }
    public String getResultJson() { return resultJson; }
    public void setResultJson(String resultJson) { this.resultJson = resultJson; }
    public String getError() { return error; }
    public void setError(String error) { this.error = error; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
