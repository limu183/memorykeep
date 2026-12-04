package com.memkeep.search.graph;

import org.springframework.data.neo4j.core.schema.GeneratedValue;
import org.springframework.data.neo4j.core.schema.Id;
import org.springframework.data.neo4j.core.schema.Node;
import org.springframework.data.neo4j.core.schema.Property;

/** 图谱实体节点：三元组的 subject / object（按租户隔离，name+tenant 唯一） */
@Node("Entity")
public class EntityNode {

    @Id
    @GeneratedValue
    private Long id;

    @Property("name")
    private String name;

    @Property("entity_type")
    private String entityType;

    @Property("tenant_id")
    private String tenantId;

    public EntityNode() {
    }

    public EntityNode(String name, String entityType, String tenantId) {
        this.name = name;
        this.entityType = entityType;
        this.tenantId = tenantId;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getEntityType() { return entityType; }
    public void setEntityType(String entityType) { this.entityType = entityType; }
    public String getTenantId() { return tenantId; }
    public void setTenantId(String tenantId) { this.tenantId = tenantId; }
}
