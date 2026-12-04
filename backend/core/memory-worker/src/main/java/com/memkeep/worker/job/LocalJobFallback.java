package com.memkeep.worker.job;

import com.memkeep.app.lifecycle.MemoryLifecycleService;
import com.memkeep.app.reflection.ReflectionService;
import com.memkeep.auth.config.AppProperties;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * 本地兜底调度（XXL-Job 未启用时，app.xxl-job.enabled=false 默认）：
 * 单机开发场景下周期执行遗忘扫描与反思任务。
 */
@Component
@ConditionalOnProperty(name = "app.xxl-job.enabled", havingValue = "false", matchIfMissing = true)
public class LocalJobFallback {

    private static final Logger log = LoggerFactory.getLogger(LocalJobFallback.class);

    private final MemoryLifecycleService lifecycleService;
    private final ReflectionService reflectionService;
    private final AppProperties props;
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "local-job-fallback");
        t.setDaemon(true);
        return t;
    });

    public LocalJobFallback(MemoryLifecycleService lifecycleService,
                            ReflectionService reflectionService,
                            AppProperties props) {
        this.lifecycleService = lifecycleService;
        this.reflectionService = reflectionService;
        this.props = props;
    }

    @PostConstruct
    public void start() {
        long interval = props.getXxlJob().getLocalFallbackIntervalMs();
        if (interval <= 0) {
            log.info("本地兜底调度已禁用");
            return;
        }
        scheduler.scheduleWithFixedDelay(this::decay, interval, interval, TimeUnit.MILLISECONDS);
        scheduler.scheduleWithFixedDelay(this::reflection, interval * 2, interval, TimeUnit.MILLISECONDS);
        log.info("本地兜底调度已启动，间隔 {}ms", interval);
    }

    void decay() {
        try {
            log.info("[本地兜底] 遗忘扫描: {}", lifecycleService.decayScan());
        } catch (Exception e) {
            log.error("[本地兜底] 遗忘扫描失败", e);
        }
    }

    void reflection() {
        try {
            log.info("[本地兜底] 反思任务: {}", reflectionService.run());
        } catch (Exception e) {
            log.error("[本地兜底] 反思任务失败", e);
        }
    }

    @PreDestroy
    public void stop() {
        scheduler.shutdownNow();
    }
}
