package com.memkeep.app.lifecycle;

import com.memkeep.auth.config.AppProperties;
import com.memkeep.domain.Memory;
import com.memkeep.domain.MemoryStatus;
import com.memkeep.domain.repository.MemoryRepository;
import com.memkeep.search.es.SearchIndexService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * 遗忘引擎（对应 MemKeep"记忆强度 + 时间衰减"双维度设计）：
 * 闲置天数 × decay-per-day 扣减强度；访问检索会强化（reinforce）。
 * 状态机：ACTIVE → DORMANT → DECAYING → PURGED（单向流转，访问强化可从 DORMANT 恢复）。
 * 状态为 DORMANT/DECAYING 的记忆不再被常规检索召回（ES status=ACTIVE 过滤）。
 */
@Service
public class MemoryLifecycleService {

    private static final Logger log = LoggerFactory.getLogger(MemoryLifecycleService.class);
    private static final BigDecimal MAX_STRENGTH = new BigDecimal("100.00");

    private final MemoryRepository memoryRepository;
    private final AppProperties props;
    private final SearchIndexService searchIndexService;

    public MemoryLifecycleService(MemoryRepository memoryRepository, AppProperties props,
                                  SearchIndexService searchIndexService) {
        this.memoryRepository = memoryRepository;
        this.props = props;
        this.searchIndexService = searchIndexService;
    }

    /** 遗忘扫描报告 */
    public record DecayReport(int scanned, int toDormant, int toDecaying, int toPurged) {
    }

    /** 遗忘扫描：全量非 PURGED 记忆按闲置天数衰减强度并流转状态 */
    @Transactional
    public DecayReport decayScan() {
        List<Memory> candidates = memoryRepository.findByStatusNot(MemoryStatus.PURGED);
        int toDormant = 0;
        int toDecaying = 0;
        int toPurged = 0;
        for (Memory memory : candidates) {
            Instant last = memory.getLastAccessAt() != null ? memory.getLastAccessAt() : memory.getUpdatedAt();
            long idleDays = Duration.between(last, Instant.now()).toDays();
            if (idleDays <= 0) {
                continue;
            }
            BigDecimal decay = BigDecimal.valueOf(props.getLifecycle().getDecayPerDay() * idleDays);
            BigDecimal newStrength = memory.getStrength().subtract(decay).max(BigDecimal.ZERO);
            memory.setStrength(newStrength);

            double s = newStrength.doubleValue();
            MemoryStatus cur = memory.getStatus();
            boolean transitioned = false;
            if (s <= props.getLifecycle().getPurgeThreshold()) {
                memory.setStatus(MemoryStatus.PURGED);
                toPurged++;
                transitioned = true;
            } else if (cur == MemoryStatus.DORMANT && s < props.getLifecycle().getDecayingThreshold()) {
                memory.setStatus(MemoryStatus.DECAYING);
                toDecaying++;
                transitioned = true;
            } else if (cur == MemoryStatus.ACTIVE && s < props.getLifecycle().getDormantThreshold()) {
                memory.setStatus(MemoryStatus.DORMANT);
                toDormant++;
                transitioned = true;
            }
            memoryRepository.save(memory);
            if (transitioned) {
                // ES 状态同步：DORMANT/DECAYING/PURGED 后不再被常规检索召回（失败由对账任务兜底）
                try {
                    searchIndexService.updateStatus(memory.getId(), memory.getStatus().name());
                } catch (Exception e) {
                    log.warn("ES 状态同步失败（待对账任务兜底）memoryId={}", memory.getId());
                }
            }
        }
        DecayReport report = new DecayReport(candidates.size(), toDormant, toDecaying, toPurged);
        log.info("遗忘扫描完成: {}", report);
        return report;
    }

    /** 访问强化：检索/读取命中时提升强度（+5），DORMANT 恢复到 ACTIVE */
    @Transactional
    public void reinforce(Memory memory) {
        BigDecimal boosted = memory.getStrength().add(new BigDecimal("5.00")).min(MAX_STRENGTH);
        memory.setStrength(boosted);
        if (memory.getStatus() == MemoryStatus.DORMANT
                && boosted.doubleValue() >= props.getLifecycle().getDormantThreshold()) {
            memory.setStatus(MemoryStatus.ACTIVE);
            try {
                searchIndexService.updateStatus(memory.getId(), MemoryStatus.ACTIVE.name());
            } catch (Exception e) {
                log.warn("ES 状态同步失败（待对账任务兜底）memoryId={}", memory.getId());
            }
            log.info("休眠记忆因访问强化恢复 ACTIVE memoryId={}", memory.getId());
        }
        memory.setAccessCount(memory.getAccessCount() + 1);
        memory.setLastAccessAt(Instant.now());
    }
}
