-- V2: 抽取任务按 memory_id 唯一，防止 MQ 消费与本地降级并发重复创建任务

-- 先清理历史重复数据（保留每个 memory_id 最早的一条）
DELETE FROM extraction_tasks a
USING extraction_tasks b
WHERE a.memory_id = b.memory_id
  AND a.created_at > b.created_at;

ALTER TABLE extraction_tasks
    ADD CONSTRAINT uk_extraction_memory UNIQUE (memory_id);
