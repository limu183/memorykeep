package com.memkeep.app.reflection;

import com.memkeep.domain.Memory;
import com.memkeep.domain.MemoryStatus;
import com.memkeep.domain.repository.MemoryRepository;
import com.memkeep.search.es.SearchIndexService;
import org.junit.jupiter.api.Test;
import org.redisson.api.RedissonClient;
import org.springframework.data.neo4j.core.Neo4jClient;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

class ReflectionServiceTest {

    /** 价值评估复活 DORMANT 记忆时，必须同步 ES status=ACTIVE */
    @Test
    void valueAssessmentSyncsEsStatus() {
        Neo4jClient neo4jClient = mock(Neo4jClient.class);
        MemoryRepository memoryRepository = mock(MemoryRepository.class);
        RedissonClient redissonClient = mock(RedissonClient.class);
        SearchIndexService searchIndexService = mock(SearchIndexService.class);

        ReflectionService service = new ReflectionService(
                neo4jClient, memoryRepository, redissonClient, searchIndexService);

        UUID id = UUID.randomUUID();
        Memory memory = mock(Memory.class);
        when(memory.getId()).thenReturn(id);
        when(memory.getStrength()).thenReturn(new BigDecimal("20.00"));
        when(memory.getAccessCount()).thenReturn(5);
        when(memoryRepository.findByStatusAndAccessCountGreaterThanEqual(MemoryStatus.DORMANT, 3))
                .thenReturn(List.of(memory));

        int reactivated = service.valueAssessment();

        assertEquals(1, reactivated);
        verify(memoryRepository).save(memory);
        verify(memory).setStatus(MemoryStatus.ACTIVE);
        verify(searchIndexService).updateStatus(id, "ACTIVE");
    }
}
