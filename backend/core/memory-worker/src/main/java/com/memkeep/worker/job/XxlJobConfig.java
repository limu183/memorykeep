package com.memkeep.worker.job;

import com.memkeep.auth.config.AppProperties;
import com.xxl.job.core.executor.impl.XxlJobSpringExecutor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** XXL-Job 执行器（app.xxl-job.enabled=true 时启用） */
@Configuration
@ConditionalOnProperty(name = "app.xxl-job.enabled", havingValue = "true")
public class XxlJobConfig {

    @Bean
    public XxlJobSpringExecutor xxlJobExecutor(AppProperties props) {
        XxlJobSpringExecutor executor = new XxlJobSpringExecutor();
        executor.setAdminAddresses(props.getXxlJob().getAdminAddresses());
        executor.setAppname(props.getXxlJob().getAppName());
        executor.setPort(props.getXxlJob().getPort());
        executor.setAccessToken(props.getXxlJob().getAccessToken());
        if (props.getXxlJob().getAddress() != null && !props.getXxlJob().getAddress().isBlank()) {
            // 容器内 Admin 需回连宿主机执行器
            executor.setAddress(props.getXxlJob().getAddress());
        }
        executor.setLogPath("logs/xxl-job");
        executor.setLogRetentionDays(7);
        return executor;
    }
}
