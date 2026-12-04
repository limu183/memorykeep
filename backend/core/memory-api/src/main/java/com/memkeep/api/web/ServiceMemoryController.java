package com.memkeep.api.web;

import com.memkeep.api.dto.MemoryDtos.MemoryCreateRequest;
import com.memkeep.api.dto.MemoryDtos.MemoryResponse;
import com.memkeep.app.memory.MemoryService;
import com.memkeep.auth.AuthPrincipal;
import com.memkeep.domain.Memory;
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

import java.util.UUID;

/** 服务面记忆接口（API Key，供 Agent 程序化调用） */
@RestController
@RequestMapping("/v1/memories")
public class ServiceMemoryController {

    private final MemoryService memoryService;

    public ServiceMemoryController(MemoryService memoryService) {
        this.memoryService = memoryService;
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
        return memoryService.list(current().tenantId(), pageable).map(ServiceMemoryController::toResponse);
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
