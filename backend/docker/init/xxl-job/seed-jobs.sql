-- 预置调度任务（memkeep-worker 分组 id=2，触发状态=运行）
use `xxl_job`;

INSERT INTO `xxl_job_info`(`job_group`, `job_desc`, `add_time`, `update_time`, `author`, `alarm_email`, `schedule_type`, `schedule_conf`, `misfire_strategy`, `executor_route_strategy`, `executor_handler`, `executor_param`, `executor_block_strategy`, `executor_timeout`, `executor_fail_retry_count`, `glue_type`, `glue_source`, `glue_remark`, `glue_updatetime`, `child_jobid`, `trigger_status`, `trigger_last_time`, `trigger_next_time`)
VALUES (2, '遗忘扫描-权重衰减', NOW(), NOW(), 'MemKeep', '', 'CRON', '0 * * * * ?', 'DO_NOTHING', 'FIRST', 'memoryDecayJobHandler', '', 'SERIAL_EXECUTION', 60, 0, 'BEAN', '', '初始化', NOW(), '', 1, 0, 0);

INSERT INTO `xxl_job_info`(`job_group`, `job_desc`, `add_time`, `update_time`, `author`, `alarm_email`, `schedule_type`, `schedule_conf`, `misfire_strategy`, `executor_route_strategy`, `executor_handler`, `executor_param`, `executor_block_strategy`, `executor_timeout`, `executor_fail_retry_count`, `glue_type`, `glue_source`, `glue_remark`, `glue_updatetime`, `child_jobid`, `trigger_status`, `trigger_last_time`, `trigger_next_time`)
VALUES (2, '反思引擎', NOW(), NOW(), 'MemKeep', '', 'CRON', '0 0/2 * * * ?', 'DO_NOTHING', 'FIRST', 'memoryReflectionJobHandler', '', 'SERIAL_EXECUTION', 120, 0, 'BEAN', '', '初始化', NOW(), '', 1, 0, 0);

INSERT INTO `xxl_job_info`(`job_group`, `job_desc`, `add_time`, `update_time`, `author`, `alarm_email`, `schedule_type`, `schedule_conf`, `misfire_strategy`, `executor_route_strategy`, `executor_handler`, `executor_param`, `executor_block_strategy`, `executor_timeout`, `executor_fail_retry_count`, `glue_type`, `glue_source`, `glue_remark`, `glue_updatetime`, `child_jobid`, `trigger_status`, `trigger_last_time`, `trigger_next_time`)
VALUES (2, 'ES/Neo4j一致性对账', NOW(), NOW(), 'MemKeep', '', 'CRON', '0 0/10 * * * ?', 'DO_NOTHING', 'FIRST', 'reconciliationJobHandler', '', 'SERIAL_EXECUTION', 300, 0, 'BEAN', '', '初始化', NOW(), '', 1, 0, 0);

SELECT id, job_desc, executor_handler, trigger_status FROM xxl_job_info;
