package com.memkeep.app.lifecycle;

import com.memkeep.auth.config.AppProperties;
import com.memkeep.domain.Memory;
import com.memkeep.domain.MemoryStatus;
import com.memkeep.domain.repository.MemoryRepository;
import com.memkeep.search.es.SearchIndexService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.mock;

class MemoryDecayBatchProcessorTest {

    private AppProperties props;
    private MemoryRepository memoryRepository;
    private SearchIndexService searchIndexService;
    private MemoryDecayBatchProcessor processor;

    @BeforeEach
    void setUp() {
        memoryRepository = mock(MemoryRepository.class);
        searchIndexService = mock(SearchIndexService.class);
        props = new AppProperties();
        processor = new MemoryDecayBatchProcessor(memoryRepository, props, searchIndexService);
    }

    private Memory memory(int daysAgo, BigDecimal strength) {
        Memory m = new Memory();
        Instant base = Instant.now().minus(daysAgo, ChronoUnit.DAYS);
        m.setStatus(MemoryStatus.ACTIVE);
        m.setStrength(strength);
        m.setLastAccessAt(base);
        m.setUpdatedAt(base);
        return m;
    }

    /** 同一天重复扫描：第二次不再扣减（幂等） */
    @Test
    void sameDayRescanDoesNotDecayTwice() {
        Memory m = memory(10, new BigDecimal("100.00"));
        Instant now = Instant.now();

        processor.processBatch(List.of(m), now);
        assertEquals(0, new BigDecimal("80.00").compareTo(m.getStrength()));
        assertNotNull(m.getLastDecayAt());

        processor.processBatch(List.of(m), now.plusSeconds(1));
        assertEquals(0, new BigDecimal("80.00").compareTo(m.getStrength()));
    }

    /** 跨日扫描：按上次扫描以来的增量天数扣减 */
    @Test
    void decaysOnlyElapsedDaysSinceLastDecay() {
        Memory m = memory(10, new BigDecimal("100.00"));
        Instant now = Instant.now();

        processor.processBatch(List.of(m), now);
        assertEquals(0, new BigDecimal("80.00").compareTo(m.getStrength()));

        processor.processBatch(List.of(m), now.plus(5, ChronoUnit.DAYS));
        assertEquals(0, new BigDecimal("70.00").compareTo(m.getStrength()));
    }

    /** 不足一天：不扣减，也不推进基准 */
    @Test
    void subDayElapsedDoesNotDecayOrAdvanceBase() {
        Memory m = memory(0, new BigDecimal("100.00"));
        Instant base = Instant.now().minus(10, ChronoUnit.HOURS);
        m.setLastDecayAt(base);

        processor.processBatch(List.of(m), Instant.now());

        assertEquals(0, new BigDecimal("100.00").compareTo(m.getStrength()));
        assertEquals(base, m.getLastDecayAt());
    }
}
