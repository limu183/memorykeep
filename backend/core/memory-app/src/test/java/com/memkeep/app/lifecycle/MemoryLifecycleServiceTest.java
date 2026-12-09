package com.memkeep.app.lifecycle;

import com.memkeep.auth.config.AppProperties;
import com.memkeep.domain.Memory;
import com.memkeep.domain.MemoryStatus;
import com.memkeep.domain.repository.MemoryRepository;
import com.memkeep.search.es.SearchIndexService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class MemoryLifecycleServiceTest {

    private MemoryRepository memoryRepository;
    private RedissonClient redissonClient;
    private RLock lock;
    private MemoryDecayBatchProcessor processor;
    private SearchIndexService searchIndexService;
    private MemoryLifecycleService service;

    @BeforeEach
    void setUp() throws InterruptedException {
        memoryRepository = mock(MemoryRepository.class);
        redissonClient = mock(RedissonClient.class);
        lock = mock(RLock.class);
        processor = mock(MemoryDecayBatchProcessor.class);
        searchIndexService = mock(SearchIndexService.class);
        AppProperties props = new AppProperties();
        props.getLifecycle().setDecayBatchSize(2);
        service = new MemoryLifecycleService(memoryRepository, props, searchIndexService, redissonClient, processor);

        when(redissonClient.getLock(anyString())).thenReturn(lock);
        when(lock.tryLock(anyLong(), anyLong(), eq(TimeUnit.SECONDS))).thenReturn(true);
        when(lock.isHeldByCurrentThread()).thenReturn(true);
    }

    private Memory memory(int daysAgo) {
        Memory m = mock(Memory.class);
        when(m.getId()).thenReturn(UUID.randomUUID());
        when(m.getUpdatedAt()).thenReturn(Instant.now().minus(daysAgo, ChronoUnit.DAYS));
        return m;
    }

    /** 多批遍历：游标取每批最后一条的 (updatedAt, id)，不重复不遗漏 */
    @Test
    void scansAllBatchesWithKeysetCursor() {
        Memory m1 = memory(3);
        Memory m2 = memory(2);
        Memory m3 = memory(1);
        when(memoryRepository.findDecayCandidates(eq(MemoryStatus.PURGED), any(Instant.class),
                any(UUID.class), any(Pageable.class)))
                .thenReturn(List.of(m1, m2), List.of(m3), List.of());
        when(processor.processBatch(anyList(), any(Instant.class)))
                .thenReturn(new MemoryDecayBatchProcessor.PageStats(2, 0, 0, 0),
                            new MemoryDecayBatchProcessor.PageStats(1, 0, 0, 0));

        var report = service.decayScan();

        assertEquals(3, report.scanned());
        ArgumentCaptor<UUID> cursorCap = ArgumentCaptor.forClass(UUID.class);
        verify(memoryRepository, times(2)).findDecayCandidates(eq(MemoryStatus.PURGED),
                any(Instant.class), cursorCap.capture(), any(Pageable.class));
        assertEquals(m2.getId(), cursorCap.getAllValues().get(1));
    }

    /** 锁竞争：未取得锁时跳过，不触发扫描 */
    @Test
    void skipsWhenLockNotAcquired() throws InterruptedException {
        when(lock.tryLock(anyLong(), anyLong(), eq(TimeUnit.SECONDS))).thenReturn(false);

        var report = service.decayScan();

        assertEquals(0, report.scanned());
        verify(memoryRepository, never()).findDecayCandidates(any(), any(), any(), any());
        verify(lock, never()).unlock();
    }

    /** 访问强化：DECAYING +5 后达到 decayingThreshold → DORMANT，并同步 ES、重置衰减基准 */
    @Test
    void decayingReinforcePromotesToDormant() {
        Memory m = new Memory();
        m.setStatus(MemoryStatus.DECAYING);
        m.setStrength(new BigDecimal("5.00"));
        m.setAccessCount(0);
        Instant oldBaseline = Instant.now().minus(5, ChronoUnit.DAYS);
        m.setLastDecayAt(oldBaseline);

        service.reinforce(m);

        assertEquals(MemoryStatus.DORMANT, m.getStatus());
        assertEquals(0, new BigDecimal("10.00").compareTo(m.getStrength()));
        assertEquals(1, m.getAccessCount());
        assertNotNull(m.getLastDecayAt());
        assertFalse(m.getLastDecayAt().isBefore(oldBaseline));
        verify(searchIndexService).updateStatus(null, "DORMANT");
    }

    /** 访问强化：DORMANT +5 后达到 dormantThreshold → ACTIVE */
    @Test
    void dormantReinforcePromotesToActive() {
        Memory m = new Memory();
        m.setStatus(MemoryStatus.DORMANT);
        m.setStrength(new BigDecimal("27.00"));
        m.setAccessCount(2);

        service.reinforce(m);

        assertEquals(MemoryStatus.ACTIVE, m.getStatus());
        assertEquals(0, new BigDecimal("32.00").compareTo(m.getStrength()));
        verify(searchIndexService).updateStatus(null, "ACTIVE");
    }

    /** 访问强化：DECAYING 未达 decayingThreshold 时保持原状态，不同步 ES */
    @Test
    void decayingReinforceStaysBelowThreshold() {
        Memory m = new Memory();
        m.setStatus(MemoryStatus.DECAYING);
        m.setStrength(new BigDecimal("3.00"));

        service.reinforce(m);

        assertEquals(MemoryStatus.DECAYING, m.getStatus());
        verify(searchIndexService, never()).updateStatus(any(), anyString());
    }
}
