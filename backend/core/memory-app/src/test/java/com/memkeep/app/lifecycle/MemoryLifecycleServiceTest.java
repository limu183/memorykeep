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

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class MemoryLifecycleServiceTest {

    private MemoryRepository memoryRepository;
    private RedissonClient redissonClient;
    private RLock lock;
    private MemoryDecayBatchProcessor processor;
    private MemoryLifecycleService service;

    @BeforeEach
    void setUp() throws InterruptedException {
        memoryRepository = mock(MemoryRepository.class);
        redissonClient = mock(RedissonClient.class);
        lock = mock(RLock.class);
        processor = mock(MemoryDecayBatchProcessor.class);
        SearchIndexService searchIndexService = mock(SearchIndexService.class);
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
}
