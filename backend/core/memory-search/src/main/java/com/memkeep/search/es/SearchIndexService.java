package com.memkeep.search.es;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch.core.SearchRequest;
import co.elastic.clients.elasticsearch.core.search.Hit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * ES 检索服务：文档索引/更新 + 关键词召回（BM25）+ knn 向量召回。
 * 单索引共置 text + dense_vector，对应 MemKeep 混合检索的 ES 侧设计。
 */
@Service
public class SearchIndexService {

    private static final Logger log = LoggerFactory.getLogger(SearchIndexService.class);

    private final ElasticsearchClient client;

    public SearchIndexService(ElasticsearchClient client) {
        this.client = client;
    }

    /** 写入/更新记忆文档（不含向量；向量抽取成功后单独补写，doc_as_upsert 避免覆盖） */
    public void indexMemory(UUID memoryId, UUID tenantId, String content) {
        try {
            Map<String, Object> doc = new LinkedHashMap<>();
            doc.put("memory_id", memoryId.toString());
            doc.put("tenant_id", tenantId.toString());
            doc.put("content", content);
            doc.put("status", "ACTIVE");
            doc.put("created_at", Instant.now().toEpochMilli());
            client.update(u -> u.index(EsIndexSetup.INDEX_MEMORY)
                            .id(memoryId.toString())
                            .doc(doc)
                            .docAsUpsert(true),
                    Map.class);
        } catch (IOException e) {
            throw new IllegalStateException("ES 文档索引失败 memoryId=" + memoryId, e);
        }
    }

    /** 同步记忆状态到 ES（DORMANT/PURGED 后不再被检索召回） */
    public void updateStatus(UUID memoryId, String status) {
        try {
            Map<String, Object> doc = new LinkedHashMap<>();
            doc.put("status", status);
            client.update(u -> u.index(EsIndexSetup.INDEX_MEMORY)
                            .id(memoryId.toString())
                            .doc(doc)
                            .docAsUpsert(false),
                    Map.class);
        } catch (IOException e) {
            throw new IllegalStateException("ES 状态更新失败 memoryId=" + memoryId, e);
        }
    }

    /** 补写记忆向量（抽取成功后异步调用） */
    public void updateVector(UUID memoryId, float[] vector) {
        try {
            List<Double> v = new ArrayList<>(vector.length);
            for (float f : vector) {
                v.add((double) f);
            }
            Map<String, Object> doc = new LinkedHashMap<>();
            doc.put("content_vector", v);
            client.update(u -> u.index(EsIndexSetup.INDEX_MEMORY)
                            .id(memoryId.toString())
                            .doc(doc)
                            .docAsUpsert(false),
                    Map.class);
        } catch (IOException e) {
            throw new IllegalStateException("ES 向量更新失败 memoryId=" + memoryId, e);
        }
    }

    /** 关键词召回（BM25），返回 [memoryId, score] */
    public List<EsHit> keywordSearch(UUID tenantId, String query, int topK) {
        try {
            SearchRequest request = SearchRequest.of(s -> s
                    .index(EsIndexSetup.INDEX_MEMORY)
                    .size(topK)
                    .query(q -> q.bool(b -> b
                            .must(m -> m.match(mm -> mm.field("content").query(query)))
                            .filter(f -> f.term(t -> t.field("tenant_id").value(tenantId.toString())))
                            .filter(f -> f.term(t -> t.field("status").value("ACTIVE"))))));
            return toHits(client.search(request, Map.class).hits().hits());
        } catch (IOException e) {
            throw new IllegalStateException("ES 关键词检索失败", e);
        }
    }

    /** knn 向量召回，返回 [memoryId, score] */
    public List<EsHit> knnSearch(UUID tenantId, float[] vector, int topK) {
        try {
            List<Float> v = new ArrayList<>(vector.length);
            for (float f : vector) {
                v.add(f);
            }
            SearchRequest request = SearchRequest.of(s -> s
                    .index(EsIndexSetup.INDEX_MEMORY)
                    .knn(k -> k
                            .field("content_vector")
                            .queryVector(v)
                            .k((long) topK)
                            .numCandidates((long) Math.max(50, topK * 5))
                            .filter(fl -> fl.term(t -> t.field("tenant_id").value(tenantId.toString())))));
            return toHits(client.search(request, Map.class).hits().hits());
        } catch (IOException e) {
            throw new IllegalStateException("ES knn 检索失败", e);
        }
    }

    /** 对账：列出索引文档（id、status、是否已有向量），limit 上限建议 <= 10000 */
    public List<EsDoc> listDocs(int limit) {
        try {
            SearchRequest request = SearchRequest.of(s -> s
                    .index(EsIndexSetup.INDEX_MEMORY)
                    .size(limit)
                    .query(q -> q.matchAll(m -> m)));
            List<EsDoc> docs = new ArrayList<>();
            for (Hit<Map> hit : client.search(request, Map.class).hits().hits()) {
                Map<?, ?> src = hit.source();
                String status = src == null ? null : String.valueOf(src.get("status"));
                boolean hasVector = src != null && src.get("content_vector") != null;
                docs.add(new EsDoc(UUID.fromString(hit.id()), status, hasVector));
            }
            return docs;
        } catch (IOException e) {
            throw new IllegalStateException("ES 文档列举失败", e);
        }
    }

    /** 对账：删除孤儿文档（PG 已不存在） */
    public void deleteDoc(UUID memoryId) {
        try {
            client.delete(d -> d.index(EsIndexSetup.INDEX_MEMORY).id(memoryId.toString()));
        } catch (IOException e) {
            throw new IllegalStateException("ES 文档删除失败 memoryId=" + memoryId, e);
        }
    }

    /** 对账用文档快照 */
    public record EsDoc(UUID memoryId, String status, boolean hasVector) {
    }

    private List<EsHit> toHits(List<Hit<Map>> hits) {
        List<EsHit> result = new ArrayList<>();
        for (Hit<Map> hit : hits) {
            if (hit.id() != null) {
                result.add(new EsHit(UUID.fromString(hit.id()), hit.score() == null ? 0.0 : hit.score()));
            }
        }
        return result;
    }

    /** ES 召回条目 */
    public record EsHit(UUID memoryId, double score) {
    }
}
