package com.memkeep.search.es;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.mapping.Property;
import co.elastic.clients.elasticsearch._types.mapping.TypeMapping;
import co.elastic.clients.elasticsearch.indices.IndexSettings;
import com.memkeep.auth.config.AppProperties;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * ES memory 索引初始化：text + dense_vector 混合检索结构。
 * 与 MemKeep 的 ES 索引设计对齐：内容全文检索 + 向量近邻检索共索引。
 */
@Component
public class EsIndexSetup {

    public static final String INDEX_MEMORY = "memkeep-memories";

    private static final Logger log = LoggerFactory.getLogger(EsIndexSetup.class);

    private final ElasticsearchClient client;
    private final int dimensions;

    public EsIndexSetup(ElasticsearchClient client, AppProperties props) {
        this.client = client;
        this.dimensions = props.getEmbedding().getDimensions();
    }

    @PostConstruct
    public void ensureIndex() {
        try {
            boolean exists = client.indices().exists(e -> e.index(INDEX_MEMORY)).value();
            if (exists) {
                log.info("ES 索引 {} 已存在", INDEX_MEMORY);
                return;
            }
            TypeMapping mapping = TypeMapping.of(m -> m
                    .properties("memory_id", p -> p.keyword(k -> k))
                    .properties("tenant_id", p -> p.keyword(k -> k))
                    .properties("status", p -> p.keyword(k -> k))
                    .properties("content", p -> p.text(t -> t.analyzer("standard")))
                    .properties("created_at", p -> p.date(d -> d))
                    .properties("content_vector", p -> p.denseVector(dv -> dv
                            .dims(dimensions)
                            .index(true)
                            .similarity("cosine"))));
            client.indices().create(c -> c.index(INDEX_MEMORY)
                    .mappings(mapping)
                    .settings(IndexSettings.of(s -> s.numberOfReplicas("0"))));
            log.info("ES 索引 {} 创建成功（vector dims={}）", INDEX_MEMORY, dimensions);
        } catch (IOException e) {
            throw new IllegalStateException("ES 索引初始化失败", e);
        }
    }

    /** 动态更新向量字段（模型维度变更时重建索引，由对账任务兜底） */
    @SuppressWarnings("unused")
    private static Property denseVector(int dims) {
        return Property.of(p -> p.denseVector(dv -> dv.dims(dims).index(true).similarity("cosine")));
    }
}
