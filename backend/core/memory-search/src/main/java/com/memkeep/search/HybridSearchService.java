package com.memkeep.search;

import com.memkeep.search.es.SearchIndexService;
import com.memkeep.search.graph.GraphService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 三路召回 + RRF 融合排序（对应 MemKeep 混合检索设计）：
 * 1. ES 关键词路（BM25，精确命中）
 * 2. ES knn 向量路（语义扩展，Python 不可用时自动跳过）
 * 3. Neo4j 图谱路（实体关系关联，Neo4j 不可用时自动跳过）
 * RRF: score = Σ 1/(k + rank)，k=60
 */
@Service
public class HybridSearchService {

    private static final Logger log = LoggerFactory.getLogger(HybridSearchService.class);
    private static final int RRF_K = 60;

    private final SearchIndexService searchIndexService;
    private final GraphService graphService;
    private final EmbedPort embedPort;

    public HybridSearchService(SearchIndexService searchIndexService,
                               GraphService graphService,
                               EmbedPort embedPort) {
        this.searchIndexService = searchIndexService;
        this.graphService = graphService;
        this.embedPort = embedPort;
    }

    /** 检索结果条目：memoryId + 融合分 + 命中路 */
    public record SearchItem(UUID memoryId, double score, List<String> lanes) {
    }

    public List<SearchItem> search(UUID tenantId, String query, int topK) {
        int recallK = Math.max(topK * 2, 20);

        // 路 1：ES 关键词
        List<SearchIndexService.EsHit> keywordHits = searchIndexService.keywordSearch(tenantId, query, recallK);

        // 路 2：ES knn 向量（AI 服务不可用 → 跳过，检索退化为关键词路）
        List<SearchIndexService.EsHit> vectorHits = List.of();
        try {
            float[] vector = embedPort.embed(query);
            vectorHits = searchIndexService.knnSearch(tenantId, vector, recallK);
        } catch (Exception e) {
            log.info("向量路降级（AI 服务不可用），仅关键词/图谱路: {}", e.getMessage());
        }

        // 路 3：Neo4j 图遍历
        List<UUID> graphHits = List.of();
        try {
            graphHits = graphService.recallByTerms(tenantId, extractTerms(query), recallK);
        } catch (Exception e) {
            log.info("图谱路降级（Neo4j 不可用），仅关键词/向量路: {}", e.getMessage());
        }

        // RRF 融合排序
        Map<UUID, Double> scores = new HashMap<>();
        Map<UUID, Set<String>> lanesByMemory = new HashMap<>();
        accumulate(scores, lanesByMemory, "keyword", keywordHits.stream().map(h -> h.memoryId()).toList());
        accumulate(scores, lanesByMemory, "vector", vectorHits.stream().map(h -> h.memoryId()).toList());
        accumulate(scores, lanesByMemory, "graph", graphHits);

        return scores.entrySet().stream()
                .map(e -> new SearchItem(e.getKey(), e.getValue(),
                        new ArrayList<>(lanesByMemory.get(e.getKey()))))
                .sorted(Comparator.comparingDouble(SearchItem::score).reversed())
                .limit(topK)
                .toList();
    }

    private void accumulate(Map<UUID, Double> scores, Map<UUID, Set<String>> lanes, String lane, List<UUID> ranked) {
        for (int i = 0; i < ranked.size(); i++) {
            UUID memoryId = ranked.get(i);
            scores.merge(memoryId, 1.0 / (RRF_K + i + 1), Double::sum);
            lanes.computeIfAbsent(memoryId, k -> new LinkedHashSet<>()).add(lane);
        }
    }

    /** 查询分词：中文按标点/空白切分，无分隔符时整句作为图谱实体匹配词 */
    static List<String> extractTerms(String query) {
        if (query == null || query.isBlank()) {
            return List.of();
        }
        String[] parts = query.split("[\\s，。；、！？,.;!?\\[\\]{}()（）“”\"']+");
        List<String> terms = new ArrayList<>();
        for (String p : parts) {
            if (!p.isBlank() && p.length() >= 2) {
                terms.add(p);
            }
        }
        if (terms.isEmpty() && !query.isBlank()) {
            terms.add(query.trim());
        }
        return terms;
    }
}
