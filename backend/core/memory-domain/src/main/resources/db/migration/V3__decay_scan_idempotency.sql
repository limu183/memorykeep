-- V3: 遗忘扫描幂等化与分页支持
-- 1) last_decay_at 作为衰减时间基准，按增量天数扣减，避免同日多次扫描重复扣减
--    历史数据保持 NULL，首次扫描时回退到旧基准（last_access_at / updated_at），行为与旧逻辑一致
-- 2) 支持 keyset 游标扫描：WHERE status <> 'PURGED' ORDER BY updated_at DESC, id DESC

ALTER TABLE memories
    ADD COLUMN last_decay_at timestamptz;

-- 游标按 (updated_at, id) 倒序推进；status <> 'PURGED' 为过滤条件，不作为索引前缀
CREATE INDEX idx_memories_decay_scan ON memories (updated_at DESC, id DESC);
