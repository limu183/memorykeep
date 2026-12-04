package com.memkeep.domain.repository;

import com.memkeep.domain.ExtractionTask;
import com.memkeep.domain.ExtractionStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ExtractionTaskRepository extends JpaRepository<ExtractionTask, UUID> {

    Optional<ExtractionTask> findByMemoryId(UUID memoryId);

    List<ExtractionTask> findByStatus(ExtractionStatus status);
}
