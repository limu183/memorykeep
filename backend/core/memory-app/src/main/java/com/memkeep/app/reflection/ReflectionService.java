package com.memkeep.app.reflection;

import com.memkeep.domain.Memory;
import com.memkeep.domain.MemoryStatus;
import com.memkeep.domain.repository.MemoryRepository;
import com.memkeep.search.es.SearchIndexService;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.neo4j.core.Neo4jClient;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * 反思引擎（对应 MemKeep 反思式自维护设计）：
 * 1. 一致性检查：同一实体对存在多个不同谓词 → 潜在图谱冲突
 * 2. 价值评估：高访问量的休眠记忆重新激活（strength+20 → ACTIVE）
 * 3. 关系权重调整：来源记忆已 PURGED 的关系边权重减半
 * Redisson 分布式锁防多节点重复执行。
 */
@Service
public class ReflectionService {

    private static final Logger log = LoggerFactory.getLogger(ReflectionService.class);
    private static final String LOCK_KEY = "MemKeep:lock:reflection";
    private static final BigDecimal REACTIVATE_BOOST = new BigDecimal("20.00");

    private final Neo4jClient neo4jClient;
    private final MemoryRepository memoryRepository;
    private final RedissonClient redissonClient;
    private final SearchIndexService searchIndexService;

    public ReflectionService(Neo4jClient neo4jClient,
                             MemoryRepository memoryRepository,
                             RedissonClient redissonClient,
                             SearchIndexService searchIndexService) {
        this.neo4jClient = neo4jClient;
        this.memoryRepository = memoryRepository;
        this.redissonClient = redissonClient;
        this.searchIndexService = searchIndexService;
    }

    /** 反思报告 */
    public record ReflectionReport(int conflictsFound, int reactivated, int weightsAdjusted) {
    }

    public ReflectionReport run() {
        RLock lock = redissonClient.getLock(LOCK_KEY);
        boolean acquired = false;
        try {
            acquired = lock.tryLock(0, 300, TimeUnit.SECONDS);
            if (!acquired) {
                log.info("反思任务已被其他节点执行，本次跳过");
                return new ReflectionReport(0, 0, 0);
            }
            return doRun();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new ReflectionReport(0, 0, 0);
        } finally {
            if (acquired && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    private ReflectionReport doRun() {
        int conflicts = consistencyCheck();
        int reactivated = valueAssessment();
        int adjusted = adjustRelationWeights();
        ReflectionReport report = new ReflectionReport(conflicts, reactivated, adjusted);
        log.info("反思任务完成: {}", report);
        return report;
    }

    /** 一致性检查：同一 subject→object 实体对出现多个不同谓词（潜在矛盾知识） */
    private int consistencyCheck() {
        Collection<Map<String, Object>> rows = neo4jClient.query(
                        "MATCH (s:`Entity`)-[r:RELATES_TO]->(o:`Entity`) " +
                        "WITH s, o, collect(DISTINCT r.predicate) AS preds " +
                        "WHERE size(preds) > 1 " +
                        "RETURN s.name AS subject, o.name AS object, preds LIMIT 50")
                .fetch().all();
        for (Map<String, Object> row : rows) {
            log.warn("图谱一致性冲突: {} - {} 谓词集合={}", row.get("subject"), row.get("object"), row.get("preds"));
        }
        return rows.size();
    }

    /** 价值评估：访问频繁（>=3 次）的休眠记忆 → 强度提升并恢复 ACTIVE，同步 ES 状态 */
    int valueAssessment() {
        List<Memory> valuable = memoryRepository
                .findByStatusAndAccessCountGreaterThanEqual(MemoryStatus.DORMANT, 3);
        for (Memory memory : valuable) {
            memory.setStrength(memory.getStrength().add(REACTIVATE_BOOST).min(new BigDecimal("100.00")));
            memory.setStatus(MemoryStatus.ACTIVE);
            memoryRepository.save(memory);
            try {
                searchIndexService.updateStatus(memory.getId(), MemoryStatus.ACTIVE.name());
            } catch (Exception e) {
                log.warn("ES 状态同步失败（待对账任务兜底）memoryId={}", memory.getId());
            }
            log.info("价值评估激活休眠记忆 memoryId={} accessCount={}", memory.getId(), memory.getAccessCount());
        }
        return valuable.size();
    }

    /** 关系权重调整：来源记忆已 PURGED 的关系边权重减半 */
    private int adjustRelationWeights() {
        List<String> purgedIds = memoryRepository.findByStatus(MemoryStatus.PURGED).stream()
                .map(m -> m.getId().toString())
                .collect(Collectors.toList());
        if (purgedIds.isEmpty()) {
            return 0;
        }
        // 分批更新，避免 IN 列表过长
        int total = 0;
        for (int i = 0; i < purgedIds.size(); i += 100) {
            List<String> batch = purgedIds.subList(i, Math.min(i + 100, purgedIds.size()));
            var summary = neo4jClient.query(
                            "MATCH (s:`Entity`)-[r:RELATES_TO]->() WHERE r.source_memory IN $ids " +
                            "SET r.weight = r.weight * 0.5 RETURN count(r) AS cnt")
                    .bind(batch).to("ids")
                    .fetch().one();
            total += summary.map(m -> ((Number) m.get("cnt")).intValue()).orElse(0);
        }
        return total;
    }
}
