package com.memkeep.search.graph;

import org.springframework.data.neo4j.repository.Neo4jRepository;

import java.util.UUID;

public interface MemoryNodeRepository extends Neo4jRepository<MemoryNode, UUID> {
}
