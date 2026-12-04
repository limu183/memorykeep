package com.memkeep.search.graph;

import org.springframework.data.neo4j.core.schema.Id;
import org.springframework.data.neo4j.core.schema.Node;
import org.springframework.data.neo4j.core.schema.Property;
import org.springframework.data.neo4j.core.schema.Relationship;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** 图谱记忆节点：与 PG 记忆一一对应，通过 MENTIONS 关联实体 */
@Node("MemoryNode")
public class MemoryNode {

    @Id
    private UUID id;

    @Property("tenant_id")
    private String tenantId;

    @Relationship(type = "MENTIONS", direction = Relationship.Direction.OUTGOING)
    private Set<EntityNode> mentions = new HashSet<>();

    public MemoryNode() {
    }

    public MemoryNode(UUID id, String tenantId) {
        this.id = id;
        this.tenantId = tenantId;
    }

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public String getTenantId() { return tenantId; }
    public void setTenantId(String tenantId) { this.tenantId = tenantId; }
    public Set<EntityNode> getMentions() { return mentions; }
    public void setMentions(Set<EntityNode> mentions) { this.mentions = mentions; }
}
