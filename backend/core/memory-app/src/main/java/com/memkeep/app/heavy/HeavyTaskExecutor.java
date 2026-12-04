package com.memkeep.app.heavy;

import com.memkeep.app.ai.AiServiceClient;
import com.memkeep.app.ai.ExtractResponse;
import com.memkeep.app.ai.GraphRagRequest;
import com.memkeep.app.exception.AiServiceUnavailableException;
import com.memkeep.app.mq.ExtractionProducer;
import com.memkeep.app.mq.HeavyTaskMessage;
import com.memkeep.domain.Memory;
import com.memkeep.domain.repository.MemoryRepository;
import com.memkeep.search.graph.GraphService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;

/**
 * 重任务执行器（memory-heavy-tasks 低并发队列消费）：
 * GRAPH_RAG：调用 Python /graphrag 做全局摘要 + 三元组抽取 → 摘要写回 memory，
 * 三元组写图谱。AI 不可用 → 延迟重试（1min，上限 5 次），超限由对账任务兜底。
 */
@Service
public class HeavyTaskExecutor {

    private static final Logger log = LoggerFactory.getLogger(HeavyTaskExecutor.class);
    private static final int MAX_RETRY = 5;

    private final AiServiceClient aiServiceClient;
    private final MemoryRepository memoryRepository;
    private final GraphService graphService;
    private final ObjectProvider<ExtractionProducer> producerProvider;

    public HeavyTaskExecutor(AiServiceClient aiServiceClient,
                             MemoryRepository memoryRepository,
                             GraphService graphService,
                             @Lazy ObjectProvider<ExtractionProducer> producerProvider) {
        this.aiServiceClient = aiServiceClient;
        this.memoryRepository = memoryRepository;
        this.graphService = graphService;
        this.producerProvider = producerProvider;
    }

    public void execute(HeavyTaskMessage message) {
        if (message.retryCount() > MAX_RETRY) {
            log.error("重任务重试超上限，放弃 memoryId={} retryCount={}", message.memoryId(), message.retryCount());
            return;
        }
        Memory memory = memoryRepository.findById(message.memoryId())
                .filter(m -> m.getTenantId().equals(message.tenantId()))
                .orElse(null);
        if (memory == null) {
            log.warn("重任务目标记忆不存在，跳过 memoryId={}", message.memoryId());
            return;
        }
        try {
            ExtractResponse resp = aiServiceClient.graphrag(new GraphRagRequest(memory.getContent()));
            if (resp.summary() != null && !resp.summary().isBlank()) {
                memory.setSummary(resp.summary());
            }
            memory.setUpdatedAt(Instant.now());
            memoryRepository.save(memory);
            graphService.upsertMemoryGraph(memory.getId(), memory.getTenantId(),
                    resp.entities() == null ? List.of() : resp.entities().stream()
                            .map(e -> new GraphService.EntityInput(e.name(), e.type())).toList(),
                    resp.triples() == null ? List.of() : resp.triples().stream()
                            .map(t -> new GraphService.TripleInput(t.subject(), t.predicate(), t.object(), t.occurredAt()))
                            .toList());
            log.info("GraphRAG 构建完成 memoryId={} entities={} triples={} summaryLen={}",
                    memory.getId(),
                    resp.entities() == null ? 0 : resp.entities().size(),
                    resp.triples() == null ? 0 : resp.triples().size(),
                    resp.summary() == null ? 0 : resp.summary().length());
        } catch (AiServiceUnavailableException e) {
            log.warn("AI 服务不可用，重任务延迟重试 memoryId={} retryCount={}", message.memoryId(), message.retryCount());
            producerProvider.getObject().submitHeavyRetry(message.nextRetry());
        } catch (Exception e) {
            log.error("重任务执行失败 memoryId={}", message.memoryId(), e);
        }
    }
}