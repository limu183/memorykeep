package com.memkeep.app.indexing;

import com.memkeep.app.mq.MemoryCreatedEvent;
import com.memkeep.search.es.SearchIndexService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 记忆创建后写入 ES 索引（事务提交后执行）。
 * 索引失败不阻塞主链路：文档缺失由 Phase 4 的 ES/PG 一致性对账任务兜底补建。
 */
@Component
public class MemoryIndexingListener {

    private static final Logger log = LoggerFactory.getLogger(MemoryIndexingListener.class);

    private final SearchIndexService searchIndexService;

    public MemoryIndexingListener(SearchIndexService searchIndexService) {
        this.searchIndexService = searchIndexService;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onMemoryCreated(MemoryCreatedEvent event) {
        try {
            searchIndexService.indexMemory(event.memoryId(), event.tenantId(), event.content());
            log.debug("记忆已写入 ES 索引 memoryId={}", event.memoryId());
        } catch (Exception e) {
            log.error("记忆写入 ES 索引失败（待对账任务补建）memoryId={}", event.memoryId(), e);
        }
    }
}
