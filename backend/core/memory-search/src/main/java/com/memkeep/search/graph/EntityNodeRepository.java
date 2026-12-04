package com.memkeep.search.graph;

import org.springframework.data.neo4j.repository.Neo4jRepository;
import org.springframework.data.neo4j.repository.query.Query;

import java.util.List;
import java.util.Optional;

public interface EntityNodeRepository extends Neo4jRepository<EntityNode, Long> {

    Optional<EntityNode> findByNameAndTenantId(String name, String tenantId);

    /**
     * 图遍历召回：实体名命中查询词 → 反查引用该实体的记忆节点
     * 对应 MemKeep 三路召回中的图谱路
     */
    @Query("MATCH (m:MemoryNode)-[:MENTIONS]->(e:`Entity`) " +
           "WHERE e.tenant_id = $tenantId AND any(t IN $terms WHERE e.name CONTAINS t) " +
           "RETURN m.id AS id LIMIT $limit")
    List<String> findMemoryIdsByEntityTerms(String tenantId, List<String> terms, int limit);
}
