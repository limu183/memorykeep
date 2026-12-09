package com.memkeep.app.lifecycle;

import com.memkeep.auth.config.AppProperties;
import com.memkeep.domain.Memory;
import com.memkeep.domain.MemoryStatus;
import com.memkeep.domain.repository.MemoryRepository;
import com.memkeep.search.es.SearchIndexService;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * 遗忘引擎（对应 MemKeep"记忆强度 + 时间衰减"双维度设计）：
 * 闲置天数 × decay-per-day 扣减强度；访问检索会强化（reinforce）。
 * 状态机：ACTIVE → DORMANT → DECAYING → PURGED（单向流转，访问强化可从 DORMANT 恢复）。
 * 状态为 DORMANT/DECAYING 的记忆不再被常规检索召回（ES status=ACTIVE 过滤）。
 *
 * 扫描幂等：基于 lastDecayAt 只扣上次扫描以来的增量天数；
 * 分布式锁保证多节点/多入口同一时刻只有一个执行；
 * keyset 游标分页（updated_at, id）避免全量加载。
 */
@Service
public class MemoryLifecycleService {

    private static final Logger log = LoggerFactory.getLogger(MemoryLifecycleService.class);
    private static final BigDecimal MAX_STRENGTH = new BigDecimal("100.00");
    private static final String DECAY_LOCK_KEY = "MemKeep:lock:decay";
    /** 游标起点：足够大的时间 + 最大 UUID，保证首次读取最新的记录 */
    private static final Instant INITIAL_CURSOR_TIME = Instant.parse("2999-12-31T23:59:59Z");
    private static final UUID INITIAL_CURSOR_ID = UUID.fromString("ffffffff-ffff-ffff-ffff-ffffffffffff");

    private final MemoryRepository memoryRepository;
    private final AppProperties props;
    private final SearchIndexService searchIndexService;
    private final RedissonClient redissonClient;
    private final MemoryDecayBatchProcessor batchProcessor;

    public MemoryLifecycleService(MemoryRepository memoryRepository, AppProperties props,
                                  SearchIndexService searchIndexService,
                                  RedissonClient redissonClient,
                                  MemoryDecayBatchProcessor batchProcessor) {
        this.memoryRepository = memoryRepository;
        this.props = props;
        this.searchIndexService = searchIndexService;
        this.redissonClient = redissonClient;
        this.batchProcessor = batchProcessor;
    }

    /** 遗忘扫描报告 */
    public record DecayReport(int scanned, int toDormant, int toDecaying, int toPurged) {
    }

    /**
     * 遗忘扫描入口：加分布式锁，避免多节点/多入口重复执行。
     * 锁在事务外获取，避免长事务持锁。
     */
    public DecayReport decayScan() {
        RLock lock = redissonClient.getLock(DECAY_LOCK_KEY);
        boolean acquired = false;
        try {
            acquired = lock.tryLock(0, props.getLifecycle().getDecayLockLeaseSeconds(), TimeUnit.SECONDS);
            if (!acquired) {
                log.info("遗忘扫描已被其他节点执行，本次跳过");
                return new DecayReport(0, 0, 0, 0);
            }
            return doDecayScan();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("遗忘扫描获取分布式锁被中断，本次跳过");
            return new DecayReport(0, 0, 0, 0);
        } finally {
            if (acquired && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    /** 按 keyset 游标逐批扫描，每批一个独立事务 */
    private DecayReport doDecayScan() {
        int batchSize = props.getLifecycle().getDecayBatchSize();
        if (batchSize <= 0) {
            batchSize = 500;
        }
        Pageable page = PageRequest.of(0, batchSize);
        Instant now = Instant.now();
        Instant cursorTime = INITIAL_CURSOR_TIME;
        UUID cursorId = INITIAL_CURSOR_ID;
        int totalScanned = 0;
        int toDormant = 0;
        int toDecaying = 0;
        int toPurged = 0;

        while (true) {
            List<Memory> batch = memoryRepository.findDecayCandidates(
                    MemoryStatus.PURGED, cursorTime, cursorId, page);
            if (batch.isEmpty()) {
                break;
            }
            // 游标基于处理前的 (updated_at, id)，处理时 @PreUpdate 会刷新 updated_at
            for (Memory m : batch) {
                cursorTime = m.getUpdatedAt();
                cursorId = m.getId();
            }
            var stats = batchProcessor.processBatch(batch, now);
            if (stats != null) {
                totalScanned += stats.scanned();
                toDormant += stats.toDormant();
                toDecaying += stats.toDecaying();
                toPurged += stats.toPurged();
            }
            if (batch.size() < batchSize) {
                break;
            }
        }

        DecayReport report = new DecayReport(totalScanned, toDormant, toDecaying, toPurged);
        log.info("遗忘扫描完成: {}", report);
        return report;
    }

    /**
     * 访问强化：检索/读取命中时提升强度（+5）。
     * DORMANT/DECAYING 按阈值逐级恢复：达到 dormantThreshold → ACTIVE；
     * DECAYING 达到 decayingThreshold → DORMANT（单次 +5 通常先回 DORMANT，多次访问再回 ACTIVE）。
     * 同时重置衰减基准 lastDecayAt，避免下次扫描重复扣减访问前的闲置时间。
     */
    @Transactional
    public void reinforce(Memory memory) {
        Instant now = Instant.now();
        BigDecimal boosted = memory.getStrength().add(new BigDecimal("5.00")).min(MAX_STRENGTH);
        memory.setStrength(boosted);

        MemoryStatus cur = memory.getStatus();
        if (cur == MemoryStatus.DORMANT || cur == MemoryStatus.DECAYING) {
            double s = boosted.doubleValue();
            MemoryStatus target = cur;
            if (s >= props.getLifecycle().getDormantThreshold()) {
                target = MemoryStatus.ACTIVE;
            } else if (cur == MemoryStatus.DECAYING && s >= props.getLifecycle().getDecayingThreshold()) {
                target = MemoryStatus.DORMANT;
            }
            if (target != cur) {
                memory.setStatus(target);
                try {
                    searchIndexService.updateStatus(memory.getId(), target.name());
                } catch (Exception e) {
                    log.warn("ES 状态同步失败（待对账任务兜底）memoryId={}", memory.getId());
                }
                log.info("记忆因访问强化恢复 {} memoryId={}", target, memory.getId());
            }
        }

        memory.setAccessCount(memory.getAccessCount() + 1);
        memory.setLastAccessAt(now);
        memory.setLastDecayAt(now);
    }
}
