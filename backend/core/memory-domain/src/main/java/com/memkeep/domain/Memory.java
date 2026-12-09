package com.memkeep.domain;

import jakarta.persistence.*;
import org.hibernate.annotations.UuidGenerator;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * 记忆主体。
 * 生命周期参考 MemKeep 遗忘引擎：ACTIVE → DORMANT → DECAYING → PURGED，
 * 由"记忆强度 + 时间衰减"双维度驱动（Phase 3 实现状态流转）。
 */
@Entity
@Table(name = "memories", indexes = @Index(name = "idx_memories_tenant", columnList = "tenant_id, status"))
public class Memory {

    @Id
    @UuidGenerator
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(nullable = false, columnDefinition = "text")
    private String content;

    @Column(columnDefinition = "text")
    private String summary;

    /** manual / document / conversation / agent */
    @Column(nullable = false, length = 32)
    private String source = "manual";

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private MemoryStatus status = MemoryStatus.ACTIVE;

    /** 记忆强度 0~100，遗忘引擎按此衰减 */
    @Column(nullable = false, precision = 5, scale = 2)
    private BigDecimal strength = new BigDecimal("100.00");

    @Column(name = "access_count", nullable = false)
    private int accessCount = 0;

    @Column(name = "last_access_at")
    private Instant lastAccessAt;

    /** 上次衰减扫描时间基准，用于增量扣减（避免同日重复扫描重复扣减） */
    @Column(name = "last_decay_at")
    private Instant lastDecayAt;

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

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public void setTenantId(UUID tenantId) { this.tenantId = tenantId; }
    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }
    public String getSummary() { return summary; }
    public void setSummary(String summary) { this.summary = summary; }
    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }
    public MemoryStatus getStatus() { return status; }
    public void setStatus(MemoryStatus status) { this.status = status; }
    public BigDecimal getStrength() { return strength; }
    public void setStrength(BigDecimal strength) { this.strength = strength; }
    public int getAccessCount() { return accessCount; }
    public void setAccessCount(int accessCount) { this.accessCount = accessCount; }
    public Instant getLastAccessAt() { return lastAccessAt; }
    public void setLastAccessAt(Instant lastAccessAt) { this.lastAccessAt = lastAccessAt; }
    public Instant getLastDecayAt() { return lastDecayAt; }
    public void setLastDecayAt(Instant lastDecayAt) { this.lastDecayAt = lastDecayAt; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
