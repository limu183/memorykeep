package com.memkeep.app.lifecycle;

import com.memkeep.auth.config.AppProperties;
import com.memkeep.domain.Memory;
import com.memkeep.domain.MemoryStatus;
import com.memkeep.domain.repository.MemoryRepository;
import com.memkeep.search.es.SearchIndexService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * 遗忘扫描的单批事务处理器。
 * 独立 bean 保证 @Transactional 经 Spring 代理生效（避免 service 内部自调用导致事务失效）。
 */
@Component
public class MemoryDecayBatchProcessor {

    private static final Logger log = LoggerFactory.getLogger(MemoryDecayBatchProcessor.class);

    private final MemoryRepository memoryRepository;
    private final AppProperties props;
    private final SearchIndexService searchIndexService;

    public MemoryDecayBatchProcessor(MemoryRepository memoryRepository, AppProperties props,
                                     SearchIndexService searchIndexService) {
        this.memoryRepository = memoryRepository;
        this.props = props;
        this.searchIndexService = searchIndexService;
    }

    /** 单批统计：已扫描 / 转 DORMANT / 转 DECAYING / 转 PURGED */
    public record PageStats(int scanned, int toDormant, int toDecaying, int toPurged) {
    }

    /** 单批处理：按上次扫描以来的增量天数扣减，并推进 lastDecayAt */
    @Transactional
    public PageStats processBatch(List<Memory> batch, Instant now) {
        int toDormant = 0;
        int toDecaying = 0;
        int toPurged = 0;
        int scanned = 0;

        for (Memory memory : batch) {
            scanned++;
            Instant base = decayBase(memory);
            long idleDays = Duration.between(base, now).toDays();
            if (idleDays <= 0) {
                // 不足一天不扣减，也不推进基准，累计到一天再扣
                continue;
            }

            BigDecimal decay = BigDecimal.valueOf(props.getLifecycle().getDecayPerDay() * idleDays);
            BigDecimal newStrength = memory.getStrength().subtract(decay).max(BigDecimal.ZERO);
            memory.setStrength(newStrength);
            // 推进到已扣减的天数边界，保留不足一天的余数，保证长期精确且同日重复扫描不重复扣
            memory.setLastDecayAt(base.plus(idleDays, ChronoUnit.DAYS));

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
        return new PageStats(scanned, toDormant, toDecaying, toPurged);
    }

    /** 衰减时间基准：lastDecayAt 优先，其次 lastAccessAt，最后 updatedAt（与旧逻辑一致） */
    private Instant decayBase(Memory memory) {
        if (memory.getLastDecayAt() != null) {
            return memory.getLastDecayAt();
        }
        if (memory.getLastAccessAt() != null) {
            return memory.getLastAccessAt();
        }
        return memory.getUpdatedAt();
    }
}
