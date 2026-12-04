package com.memkeep.domain.repository;

import com.memkeep.domain.Memory;
import com.memkeep.domain.MemoryStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface MemoryRepository extends JpaRepository<Memory, UUID> {

    Page<Memory> findByTenantId(UUID tenantId, Pageable pageable);

    List<Memory> findByStatusNot(MemoryStatus status);

    List<Memory> findByStatus(MemoryStatus status);

    List<Memory> findByStatusAndAccessCountGreaterThanEqual(MemoryStatus status, int accessCount);
}
