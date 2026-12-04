package com.memkeep.worker.job;

import com.memkeep.app.lifecycle.MemoryLifecycleService;
import com.memkeep.app.reconcile.ReconciliationService;
import com.memkeep.app.reflection.ReflectionService;
import com.xxl.job.core.context.XxlJobHelper;
import com.xxl.job.core.handler.annotation.XxlJob;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * XXL-Job 调度任务（由调度中心触发，需 app.xxl-job.enabled=true）：
 * - memoryDecayJobHandler：遗忘扫描 / 权重衰减
 * - memoryReflectionJobHandler：反思引擎
 */
@Component
public class LifecycleJobs {

    private static final Logger log = LoggerFactory.getLogger(LifecycleJobs.class);

    private final MemoryLifecycleService lifecycleService;
    private final ReflectionService reflectionService;
    private final ReconciliationService reconciliationService;

    public LifecycleJobs(MemoryLifecycleService lifecycleService,
                         ReflectionService reflectionService,
                         ReconciliationService reconciliationService) {
        this.lifecycleService = lifecycleService;
        this.reflectionService = reflectionService;
        this.reconciliationService = reconciliationService;
    }

    /** 遗忘扫描 / 权重衰减 */
    @XxlJob("memoryDecayJobHandler")
    public void decayJob() {
        var report = lifecycleService.decayScan();
        XxlJobHelper.log("遗忘扫描完成: {}", report);
        log.info("[XXL-Job] 遗忘扫描完成: {}", report);
    }

    /** 反思引擎：一致性检查 / 价值评估 / 关系权重调整 */
    @XxlJob("memoryReflectionJobHandler")
    public void reflectionJob() {
        var report = reflectionService.run();
        XxlJobHelper.log("反思任务完成: {}", report);
        log.info("[XXL-Job] 反思任务完成: {}", report);
    }

    /** ES/Neo4j 与 PG 一致性对账 */
    @XxlJob("reconciliationJobHandler")
    public void reconciliationJob() {
        var report = reconciliationService.run();
        XxlJobHelper.log("一致性对账完成: {}", report);
        log.info("[XXL-Job] 一致性对账完成: {}", report);
    }
}
