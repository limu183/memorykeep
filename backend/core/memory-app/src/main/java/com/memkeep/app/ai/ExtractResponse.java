package com.memkeep.app.ai;

import java.util.List;

/** LLM 实体抽取响应（Python /extract 契约） */
public record ExtractResponse(List<Entity> entities, List<Triple> triples, String summary) {

    public record Entity(String name, String type) {
    }

    public record Triple(String subject, String predicate, String object, String occurredAt) {
    }
}
