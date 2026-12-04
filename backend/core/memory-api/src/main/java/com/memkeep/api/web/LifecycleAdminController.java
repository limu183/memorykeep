package com.memkeep.api.web;

import com.memkeep.app.lifecycle.MemoryLifecycleService;
import com.memkeep.app.mq.ExtractionProducer;
import com.memkeep.app.reconcile.ReconciliationService;
import com.memkeep.app.reflection.ReflectionService;
import com.memkeep.auth.AuthPrincipal;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** 管理面生命周期接口（JWT）：手动触发遗忘扫描、反思与对账任务 */
@RestController
@RequestMapping("/api/lifecycle")
public class LifecycleAdminController {

    private final MemoryLifecycleService lifecycleService;
    private final ReflectionService reflectionService;
    private final ReconciliationService reconciliationService;
    private final ExtractionProducer extractionProducer;

    public LifecycleAdminController(MemoryLifecycleService lifecycleService,
                                    ReflectionService reflectionService,
                                    ReconciliationService reconciliationService,
                                    ExtractionProducer extractionProducer) {
        this.lifecycleService = lifecycleService;
        this.reflectionService = reflectionService;
        this.reconciliationService = reconciliationService;
        this.extractionProducer = extractionProducer;
    }

    @PostMapping("/decay-scan")
    public MemoryLifecycleService.DecayReport decayScan() {
        return lifecycleService.decayScan();
    }

    @PostMapping("/reflection")
    public ReflectionService.ReflectionReport reflection() {
        return reflectionService.run();
    }

    /** 异步触发：投递 reflection-tasks 队列（消费者受 Redisson 锁保护） */
    @PostMapping("/reflection-async")
    public Map<String, Object> reflectionAsync() {
        extractionProducer.submitReflection(current().tenantId());
        return Map.of("queued", true);
    }

    @PostMapping("/reconciliation")
    public ReconciliationService.ReconciliationReport reconciliation() {
        return reconciliationService.run();
    }

    private static AuthPrincipal current() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof AuthPrincipal principal)) {
            throw new IllegalStateException("未认证");
        }
        return principal;
    }
}
