package com.memkeep.api.web;

import com.memkeep.api.dto.MemoryDtos.MemoryCreateRequest;
import com.memkeep.api.dto.MemoryDtos.MemoryResponse;
import com.memkeep.app.exception.NotFoundException;
import com.memkeep.app.memory.MemoryService;
import com.memkeep.app.mq.ExtractionProducer;
import com.memkeep.app.mq.HeavyTaskMessage;
import com.memkeep.auth.AuthPrincipal;
import com.memkeep.domain.Memory;
import com.memkeep.domain.repository.MemoryRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

/** 管理面记忆接口（JWT） */
@RestController
@RequestMapping("/api/memories")
public class MemoryController {

    private final MemoryService memoryService;
    private final MemoryRepository memoryRepository;
    private final ExtractionProducer extractionProducer;

    public MemoryController(MemoryService memoryService,
                            MemoryRepository memoryRepository,
                            ExtractionProducer extractionProducer) {
        this.memoryService = memoryService;
        this.memoryRepository = memoryRepository;
        this.extractionProducer = extractionProducer;
    }

    @PostMapping
    public MemoryResponse create(@RequestBody MemoryCreateRequest request) {
        AuthPrincipal principal = current();
        return toResponse(memoryService.create(principal.tenantId(), request.content(), request.source()));
    }

    @GetMapping("/{id}")
    public MemoryResponse get(@PathVariable UUID id) {
        return toResponse(memoryService.get(current().tenantId(), id));
    }

    @GetMapping
    public Page<MemoryResponse> list(@PageableDefault(size = 20) Pageable pageable) {
        return memoryService.list(current().tenantId(), pageable).map(MemoryController::toResponse);
    }

    /** 手动触发 GraphRAG 构建（投递 memory-heavy-tasks 低并发队列） */
    @PostMapping("/{id}/graphrag")
    public Map<String, Object> buildGraphRag(@PathVariable UUID id) {
        AuthPrincipal principal = current();
        Memory memory = memoryRepository.findById(id)
                .filter(m -> m.getTenantId().equals(principal.tenantId()))
                .orElseThrow(() -> new NotFoundException("记忆不存在: " + id));
        extractionProducer.submitHeavy(new HeavyTaskMessage(memory.getId(), memory.getTenantId(),
                HeavyTaskMessage.TYPE_GRAPH_RAG, 0));
        return Map.of("queued", true, "memoryId", memory.getId(), "taskType", HeavyTaskMessage.TYPE_GRAPH_RAG);
    }

    private static AuthPrincipal current() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof AuthPrincipal principal)) {
            throw new IllegalStateException("未认证");
        }
        return principal;
    }

    private static MemoryResponse toResponse(Memory m) {
        return new MemoryResponse(m.getId(), m.getContent(), m.getSummary(), m.getSource(),
                m.getStatus().name(), m.getStrength(), m.getAccessCount(), m.getCreatedAt(), m.getUpdatedAt());
    }
}
