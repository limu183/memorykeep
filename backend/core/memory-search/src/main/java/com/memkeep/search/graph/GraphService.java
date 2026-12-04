package com.memkeep.search.graph;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.neo4j.core.Neo4jClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * 图谱服务：抽取三元组写入 Neo4j（Entity/RELATES_TO/MENTIONS）+ 图遍历召回。
 * 对应 MemKeep 图优先架构的 Java 侧实现（机器生成关系，Phase 3 反思引擎做人工优化）。
 */
@Service
public class GraphService {

    private static final Logger log = LoggerFactory.getLogger(GraphService.class);

    private final Neo4jClient neo4jClient;
    private final EntityNodeRepository entityNodeRepository;

    public GraphService(Neo4jClient neo4jClient, EntityNodeRepository entityNodeRepository) {
        this.neo4jClient = neo4jClient;
        this.entityNodeRepository = entityNodeRepository;
    }

    /** 三元组输入（与 memory-app 的 ExtractResponse 解耦） */
    public record TripleInput(String subject, String predicate, String object, String occurredAt) {
    }

    public record EntityInput(String name, String type) {
    }

    /** 抽取结果写图谱：实体 MERGE（name+tenant 唯一）、关系 MERGE、记忆-实体 MENTIONS */
    @Transactional
    public void upsertMemoryGraph(UUID memoryId, UUID tenantId, List<EntityInput> entities, List<TripleInput> triples) {
        String tenant = tenantId.toString();
        for (EntityInput e : entities) {
            if (e.name() == null || e.name().isBlank()) {
                continue;
            }
            neo4jClient.query("MERGE (s:`Entity` {name: $name, tenant_id: $tenantId}) " +
                            "ON CREATE SET s.entity_type = $type " +
                            "MERGE (m:MemoryNode {id: $memoryId}) " +
                            "ON CREATE SET m.tenant_id = $tenantId " +
                            "MERGE (m)-[:MENTIONS]->(s)")
                    .bind(e.name()).to("name")
                    .bind(tenant).to("tenantId")
                    .bind(e.type() == null ? "UNKNOWN" : e.type()).to("type")
                    .bind(memoryId.toString()).to("memoryId")
                    .run();
        }
        for (TripleInput t : triples) {
            if (t.subject() == null || t.object() == null || t.predicate() == null) {
                continue;
            }
            neo4jClient.query("MERGE (s:`Entity` {name: $subject, tenant_id: $tenantId}) " +
                            "MERGE (o:`Entity` {name: $object, tenant_id: $tenantId}) " +
                            "MERGE (m:MemoryNode {id: $memoryId}) " +
                            "ON CREATE SET m.tenant_id = $tenantId " +
                            "MERGE (m)-[:MENTIONS]->(s) " +
                            "MERGE (m)-[:MENTIONS]->(o) " +
                            "MERGE (s)-[r:RELATES_TO {predicate: $predicate}]->(o) " +
                            "ON CREATE SET r.weight = 1.0, r.occurred_at = $occurredAt, r.source_memory = $memoryId " +
                            "ON MATCH SET r.weight = coalesce(r.weight, 1.0) + 0.1")
                    .bind(memoryId.toString()).to("memoryId")
                    .bind(tenant).to("tenantId")
                    .bind(t.subject()).to("subject")
                    .bind(t.object()).to("object")
                    .bind(t.predicate()).to("predicate")
                    .bind(t.occurredAt()).to("occurredAt")
                    .run();
        }
        log.info("图谱写入完成 memoryId={} entities={} triples={}", memoryId, entities.size(), triples.size());
    }

    /** 对账：列出图谱中全部 MemoryNode id */
    public List<String> listMemoryNodeIds() {
        return neo4jClient.query("MATCH (m:MemoryNode) RETURN m.id AS id LIMIT 10000")
                .fetch().all().stream()
                .map(row -> String.valueOf(row.get("id")))
                .toList();
    }

    /** 对账：删除孤儿 MemoryNode（PG 记忆已不存在） */
    public void deleteMemoryNode(UUID memoryId) {
        neo4jClient.query("MATCH (m:MemoryNode {id: $id}) DETACH DELETE m")
                .bind(memoryId.toString()).to("id")
                .run();
    }

    /** 图遍历召回：实体名命中查询词 → 反查 MENTIONS 该实体的记忆 */
    public List<UUID> recallByTerms(UUID tenantId, List<String> terms, int limit) {
        if (terms == null || terms.isEmpty()) {
            return List.of();
        }
        List<String> ids = entityNodeRepository.findMemoryIdsByEntityTerms(
                tenantId.toString(), terms, limit);
        return ids.stream().map(UUID::fromString).toList();
    }
}
