package com.memkeep.api.web;

import com.memkeep.app.exception.NotFoundException;
import com.memkeep.app.memory.MemoryService;
import com.memkeep.auth.AuthPrincipal;
import com.memkeep.domain.Memory;
import com.memkeep.search.HybridSearchService;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** 服务面检索接口（API Key）：三路召回 + RRF 融合排序 */
@RestController
public class SearchController {

    private final HybridSearchService hybridSearchService;
    private final MemoryService memoryService;

    public SearchController(HybridSearchService hybridSearchService, MemoryService memoryService) {
        this.hybridSearchService = hybridSearchService;
        this.memoryService = memoryService;
    }

    @GetMapping("/v1/memories/search")
    public SearchResponse search(@RequestParam String q,
                                 @RequestParam(defaultValue = "10") int topK) {
        AuthPrincipal principal = current();
        List<HybridSearchService.SearchItem> items =
                hybridSearchService.search(principal.tenantId(), q, Math.min(Math.max(topK, 1), 50));
        // 用 PG 数据补全内容展示
        List<Item> results = items.stream()
                .map(item -> new Item(item.memoryId(), contentOf(principal.tenantId(), item.memoryId()),
                        item.score(), item.lanes()))
                .toList();
        return new SearchResponse(q, results);
    }

    /** 读取内容并顺带触发访问强化（get 内部会 reinforce）；复用 get 避免二次查询 */
    private String contentOf(UUID tenantId, UUID memoryId) {
        try {
            Memory m = memoryService.get(tenantId, memoryId);
            return m.getContent();
        } catch (NotFoundException e) {
            return null;
        }
    }

    public record Item(UUID memoryId, String content, double score, List<String> lanes) {
    }

    public record SearchResponse(String query, List<Item> results) {
    }

    private static AuthPrincipal current() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof AuthPrincipal principal)) {
            throw new IllegalStateException("未认证");
        }
        return principal;
    }
}
