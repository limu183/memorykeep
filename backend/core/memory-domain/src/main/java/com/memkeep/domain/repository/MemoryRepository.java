package com.memkeep.domain.repository;

import com.memkeep.domain.Memory;
import com.memkeep.domain.MemoryStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface MemoryRepository extends JpaRepository<Memory, UUID> {

    Page<Memory> findByTenantId(UUID tenantId, Pageable pageable);

    List<Memory> findByStatusNot(MemoryStatus status);

    List<Memory> findByStatus(MemoryStatus status);

    List<Memory> findByStatusAndAccessCountGreaterThanEqual(MemoryStatus status, int accessCount);

    /**
     * 遗忘扫描候选：keyset 游标分页，按 (updated_at, id) 倒序逐批读取，避免全量加载。
     * 游标取上一批最后一条的 (updatedAt, id)；Pageable 控制每批大小。
     */
    @Query("""
            SELECT m FROM Memory m
            WHERE m.status <> :status
              AND (m.updatedAt < :cursorUpdatedAt
                   OR (m.updatedAt = :cursorUpdatedAt AND m.id < :cursorId))
            ORDER BY m.updatedAt DESC, m.id DESC
            """)
    List<Memory> findDecayCandidates(@Param("status") MemoryStatus status,
                                     @Param("cursorUpdatedAt") Instant cursorUpdatedAt,
                                     @Param("cursorId") UUID cursorId,
                                     Pageable pageable);
}
