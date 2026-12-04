package com.memkeep.app.extraction;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import com.memkeep.app.ai.AiServiceClient;
import com.memkeep.app.ai.EmbedRequest;
import com.memkeep.app.ai.ExtractRequest;
import com.memkeep.app.ai.ExtractResponse;
import com.memkeep.app.exception.AiServiceUnavailableException;
import com.memkeep.app.mq.ExtractionMessage;
import com.memkeep.app.mq.ExtractionProducer;
import com.memkeep.domain.ExtractionStatus;
import com.memkeep.domain.ExtractionTask;
import com.memkeep.domain.repository.ExtractionTaskRepository;
import com.memkeep.domain.repository.MemoryRepository;
import com.memkeep.search.EmbedPort;
import com.memkeep.search.es.SearchIndexService;
import com.memkeep.search.graph.GraphService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/**
 * 记忆抽取执行器：调用 Python AI 服务做 LLM 三元组抽取并落库。
 * 成功后：三元组写 Neo4j 图谱、向量补写 ES（失败仅告警，对账任务兜底）。
 * AI 服务不可用时任务进入 RETRY_PENDING，并投递 ai-retry-tasks 延迟重试（上限 5 次）。
 */
@Service
public class ExtractionExecutor {

    private static final Logger log = LoggerFactory.getLogger(ExtractionExecutor.class);
    private static final int MAX_RETRY = 5;

    private final AiServiceClient aiServiceClient;
    private final ExtractionTaskRepository taskRepository;
    private final MemoryRepository memoryRepository;
    private final ObjectMapper objectMapper;
    private final GraphService graphService;
    private final SearchIndexService searchIndexService;
    private final EmbedPort embedPort;
    private final ObjectProvider<ExtractionProducer> producerProvider;

    public ExtractionExecutor(AiServiceClient aiServiceClient,
                              ExtractionTaskRepository taskRepository,
                              MemoryRepository memoryRepository,
                              ObjectMapper objectMapper,
                              GraphService graphService,
                              SearchIndexService searchIndexService,
                              EmbedPort embedPort,
                              @Lazy ObjectProvider<ExtractionProducer> producerProvider) {
        this.aiServiceClient = aiServiceClient;
        this.taskRepository = taskRepository;
        this.memoryRepository = memoryRepository;
        this.objectMapper = objectMapper;
        this.graphService = graphService;
        this.searchIndexService = searchIndexService;
        this.embedPort = embedPort;
        this.producerProvider = producerProvider;
    }

    @Transactional
    public void execute(ExtractionMessage message) {
        var memoryId = message.memoryId();
        ExtractionTask task = taskRepository.findByMemoryId(memoryId).orElse(null);
        if (task == null) {
            try {
                // saveAndFlush 立即触发唯一约束校验，MQ 消费与本地降级并发时只保留一个任务
                task = taskRepository.saveAndFlush(ExtractionTask.pending(memoryId));
            } catch (DataIntegrityViolationException e) {
                log.info("抽取任务已由并发执行创建，跳过本次 memoryId={}", memoryId);
                return;
            }
        }
        task.setStatus(ExtractionStatus.RUNNING);
        task = taskRepository.save(task);

        try {
            ExtractResponse response = aiServiceClient.extract(new ExtractRequest(message.content(), null));
            String json = objectMapper.writeValueAsString(response);
            task.setResultJson(json);
            task.setStatus(ExtractionStatus.DONE);
            log.info("记忆抽取完成 memoryId={} entities={} triples={}",
                    memoryId,
                    response.entities() == null ? 0 : response.entities().size(),
                    response.triples() == null ? 0 : response.triples().size());
            taskRepository.save(task);

            var memory = memoryRepository.findById(memoryId).orElse(null);
            if (memory != null) {
                memory.setUpdatedAt(Instant.now());
                memoryRepository.save(memory);
                postProcess(memory, response);
            }
        } catch (AiServiceUnavailableException e) {
            log.warn("AI 服务不可用，抽取任务待重试 memoryId={}", memoryId);
            task.setStatus(ExtractionStatus.RETRY_PENDING);
            task.setError(e.getMessage());
            task.setRetryCount(task.getRetryCount() + 1);
            taskRepository.save(task);
            if (task.getRetryCount() <= MAX_RETRY) {
                producerProvider.getObject()
                        .submitRetry(memoryId, message.content());
            } else {
                log.error("抽取任务重试超上限，停止重试 memoryId={} retryCount={}", memoryId, task.getRetryCount());
            }
        } catch (Exception e) {
            log.error("记忆抽取失败 memoryId={}", memoryId, e);
            task.setStatus(ExtractionStatus.FAILED);
            task.setError(e.getMessage());
            task.setRetryCount(task.getRetryCount() + 1);
            taskRepository.save(task);
        }
    }

    /** 抽取成功后的图谱写入与向量补写（失败仅告警，Phase 4 对账任务兜底） */
    private void postProcess(com.memkeep.domain.Memory memory, ExtractResponse response) {
        try {
            graphService.upsertMemoryGraph(
                    memory.getId(),
                    memory.getTenantId(),
                    response.entities() == null ? List.of() : response.entities().stream()
                            .map(e -> new GraphService.EntityInput(e.name(), e.type())).toList(),
                    response.triples() == null ? List.of() : response.triples().stream()
                            .map(t -> new GraphService.TripleInput(t.subject(), t.predicate(), t.object(), t.occurredAt()))
                            .toList());
        } catch (Exception e) {
            log.error("图谱写入失败（待对账任务兜底）memoryId={}", memory.getId(), e);
        }
        try {
            float[] vector = embedPort.embed(memory.getContent());
            searchIndexService.updateVector(memory.getId(), vector);
            log.debug("记忆向量已补写 ES memoryId={}", memory.getId());
        } catch (Exception e) {
            log.warn("向量补写失败（关键词路可用，向量待对账任务兜底）memoryId={}", memory.getId(), e);
        }
    }
}
