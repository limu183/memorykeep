package com.memkeep.app.reconcile;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.memkeep.app.ai.ExtractResponse;
import com.memkeep.search.EmbedPort;
import com.memkeep.search.es.SearchIndexService;
import com.memkeep.search.graph.GraphService;
import com.memkeep.domain.ExtractionStatus;
import com.memkeep.domain.ExtractionTask;
import com.memkeep.domain.Memory;
import com.memkeep.domain.MemoryStatus;
import com.memkeep.domain.repository.ExtractionTaskRepository;
import com.memkeep.domain.repository.MemoryRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * ES/Neo4j 与 PG 一致性对账（XXL-Job 周期执行，也可管理面手动触发）：
 * 1. PG -> ES：缺失文档补建、状态不一致同步、孤儿文档删除
 * 2. PG -> Neo4j：抽取完成但图谱缺失的记忆按 resultJson 重建、孤儿节点删除
 * 3. 向量回填：抽取完成但 ES 缺向量的记忆重新 embedding（AI 不可用时跳过）
 */
@Service
public class ReconciliationService {

    private static final Logger log = LoggerFactory.getLogger(ReconciliationService.class);

    private final MemoryRepository memoryRepository;
    private final ExtractionTaskRepository extractionTaskRepository;
    private final SearchIndexService searchIndexService;
    private final GraphService graphService;
    private final EmbedPort embedPort;
    private final ObjectMapper objectMapper;

    public ReconciliationService(MemoryRepository memoryRepository,
                                 ExtractionTaskRepository extractionTaskRepository,
                                 SearchIndexService searchIndexService,
                                 GraphService graphService,
                                 EmbedPort embedPort,
                                 ObjectMapper objectMapper) {
        this.memoryRepository = memoryRepository;
        this.extractionTaskRepository = extractionTaskRepository;
        this.searchIndexService = searchIndexService;
        this.graphService = graphService;
        this.embedPort = embedPort;
        this.objectMapper = objectMapper;
    }

    /** 对账报告 */
    public record ReconciliationReport(int esReindexed, int esStatusSynced, int esOrphansDeleted,
                                       int graphRebuilt, int graphOrphansDeleted, int vectorsBackfilled) {
    }

    @Transactional(readOnly = true)
    public ReconciliationReport run() {
        List<Memory> memories = memoryRepository.findAll();
        Set<String> pgIds = memories.stream().map(m -> m.getId().toString()).collect(Collectors.toSet());
        Map<String, Memory> pgById = memories.stream()
                .collect(Collectors.toMap(m -> m.getId().toString(), Function.identity()));

        int esReindexed = 0;
        int esStatusSynced = 0;
        int esOrphansDeleted = 0;
        try {
            Set<String> esIds = new HashSet<>();
            for (SearchIndexService.EsDoc doc : searchIndexService.listDocs(10000)) {
                String id = doc.memoryId().toString();
                esIds.add(id);
                if (!pgIds.contains(id)) {
                    searchIndexService.deleteDoc(doc.memoryId());
                    esOrphansDeleted++;
                } else {
                    Memory m = pgById.get(id);
                    if (!doc.status().equals(m.getStatus().name())) {
                        searchIndexService.updateStatus(m.getId(), m.getStatus().name());
                        esStatusSynced++;
                    }
                }
            }
            for (Memory m : memories) {
                if (m.getStatus() == MemoryStatus.PURGED) {
                    continue;
                }
                if (!esIds.contains(m.getId().toString())) {
                    searchIndexService.indexMemory(m.getId(), m.getTenantId(), m.getContent());
                    esReindexed++;
                }
            }
        } catch (Exception e) {
            log.error("ES 对账失败（下轮重试）", e);
        }

        int graphRebuilt = 0;
        int graphOrphansDeleted = 0;
        try {
            Set<String> graphIds = new HashSet<>(graphService.listMemoryNodeIds());
            Map<UUID, String> doneResults = extractionTaskRepository.findByStatus(ExtractionStatus.DONE).stream()
                    .collect(Collectors.toMap(ExtractionTask::getMemoryId,
                            t -> t.getResultJson() == null ? "" : t.getResultJson()));
            for (Memory m : memories) {
                if (!graphIds.contains(m.getId().toString()) && doneResults.containsKey(m.getId())) {
                    rebuildGraph(m, doneResults.get(m.getId()));
                    graphRebuilt++;
                }
            }
            for (String graphId : graphIds) {
                if (!pgIds.contains(graphId)) {
                    graphService.deleteMemoryNode(UUID.fromString(graphId));
                    graphOrphansDeleted++;
                }
            }
        } catch (Exception e) {
            log.error("Neo4j 对账失败（下轮重试）", e);
        }

        int vectorsBackfilled = 0;
        try {
            Set<String> withVector = new HashSet<>();
            for (SearchIndexService.EsDoc doc : searchIndexService.listDocs(10000)) {
                if (doc.hasVector()) {
                    withVector.add(doc.memoryId().toString());
                }
            }
            Set<UUID> doneIds = extractionTaskRepository.findByStatus(ExtractionStatus.DONE).stream()
                    .map(ExtractionTask::getMemoryId)
                    .collect(Collectors.toSet());
            for (Memory m : memories) {
                if (m.getStatus() != MemoryStatus.PURGED
                        && doneIds.contains(m.getId())
                        && !withVector.contains(m.getId().toString())) {
                    try {
                        float[] vector = embedPort.embed(m.getContent());
                        searchIndexService.updateVector(m.getId(), vector);
                        vectorsBackfilled++;
                    } catch (Exception e) {
                        log.info("向量回填跳过（AI 服务不可用）memoryId={}", m.getId());
                        break;
                    }
                }
            }
        } catch (Exception e) {
            log.error("向量回填对账失败（下轮重试）", e);
        }

        ReconciliationReport report = new ReconciliationReport(
                esReindexed, esStatusSynced, esOrphansDeleted, graphRebuilt, graphOrphansDeleted, vectorsBackfilled);
        log.info("一致性对账完成: {}", report);
        return report;
    }

    /** 按抽取结果 JSON 重建图谱 */
    private void rebuildGraph(Memory memory, String resultJson) {
        try {
            if (resultJson == null || resultJson.isBlank()) {
                return;
            }
            ExtractResponse resp = objectMapper.readValue(resultJson, ExtractResponse.class);
            graphService.upsertMemoryGraph(memory.getId(), memory.getTenantId(),
                    resp.entities() == null ? List.of() : resp.entities().stream()
                            .map(e -> new GraphService.EntityInput(e.name(), e.type())).toList(),
                    resp.triples() == null ? List.of() : resp.triples().stream()
                            .map(t -> new GraphService.TripleInput(t.subject(), t.predicate(), t.object(), t.occurredAt()))
                            .toList());
        } catch (Exception e) {
            log.error("图谱重建失败 memoryId={}", memory.getId(), e);
        }
    }
}
