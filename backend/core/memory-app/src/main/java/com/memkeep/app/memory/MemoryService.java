package com.memkeep.app.memory;

import com.memkeep.app.exception.NotFoundException;
import com.memkeep.app.lifecycle.MemoryLifecycleService;
import com.memkeep.app.mq.MemoryCreatedEvent;
import com.memkeep.domain.ExtractionTask;
import com.memkeep.domain.Memory;
import com.memkeep.domain.repository.ExtractionTaskRepository;
import com.memkeep.domain.repository.MemoryRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class MemoryService {

    private final MemoryRepository memoryRepository;
    private final ExtractionTaskRepository extractionTaskRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final MemoryLifecycleService lifecycleService;

    public MemoryService(MemoryRepository memoryRepository,
                         ExtractionTaskRepository extractionTaskRepository,
                         ApplicationEventPublisher eventPublisher,
                         MemoryLifecycleService lifecycleService) {
        this.memoryRepository = memoryRepository;
        this.extractionTaskRepository = extractionTaskRepository;
        this.eventPublisher = eventPublisher;
        this.lifecycleService = lifecycleService;
    }

    /** 写入记忆：PG 落库即返回，实体抽取在事务提交后异步进行 */
    @Transactional
    public Memory create(UUID tenantId, String content, String source) {
        Memory memory = new Memory();
        memory.setTenantId(tenantId);
        memory.setContent(content);
        memory.setSource(source == null || source.isBlank() ? "manual" : source);
        memory = memoryRepository.save(memory);

        extractionTaskRepository.save(ExtractionTask.pending(memory.getId()));
        // AFTER_COMMIT 监听器会读取该事件并投递抽取任务、写入 ES 索引
        eventPublisher.publishEvent(new MemoryCreatedEvent(memory.getId(), memory.getTenantId(), content));
        return memory;
    }

    /** 读取记忆并累积访问强度（遗忘引擎的访问强化路径） */
    @Transactional
    public Memory get(UUID tenantId, UUID id) {
        Memory memory = memoryRepository.findById(id)
                .filter(m -> m.getTenantId().equals(tenantId))
                .orElseThrow(() -> new NotFoundException("记忆不存在: " + id));
        lifecycleService.reinforce(memory);
        return memory;
    }

    @Transactional(readOnly = true)
    public Page<Memory> list(UUID tenantId, Pageable pageable) {
        return memoryRepository.findByTenantId(tenantId, pageable);
    }
}
