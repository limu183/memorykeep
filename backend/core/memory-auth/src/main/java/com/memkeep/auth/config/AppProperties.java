package com.memkeep.auth.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** 应用配置（app.*） */
@ConfigurationProperties(prefix = "app")
public class AppProperties {

    private final Ai ai = new Ai();
    private final Security security = new Security();
    private final Embedding embedding = new Embedding();
    private final Lifecycle lifecycle = new Lifecycle();
    private final XxlJob xxlJob = new XxlJob();

    public Ai getAi() { return ai; }
    public Security getSecurity() { return security; }
    public Embedding getEmbedding() { return embedding; }
    public Lifecycle getLifecycle() { return lifecycle; }
    public XxlJob getXxlJob() { return xxlJob; }

    public static class Lifecycle {
        /** 每闲置一天衰减的强度值 */
        private double decayPerDay = 2.0;
        /** 低于该强度 → DORMANT */
        private double dormantThreshold = 30.0;
        /** 低于该强度 → DECAYING */
        private double decayingThreshold = 10.0;
        /** 低于等于该强度 → PURGED（软删除） */
        private double purgeThreshold = 0.0;
        /** 遗忘扫描每批大小（keyset 游标分页） */
        private int decayBatchSize = 500;
        /** 遗忘扫描分布式锁租约时间（秒），需大于单次扫描耗时 */
        private long decayLockLeaseSeconds = 600;

        public double getDecayPerDay() { return decayPerDay; }
        public void setDecayPerDay(double decayPerDay) { this.decayPerDay = decayPerDay; }
        public double getDormantThreshold() { return dormantThreshold; }
        public void setDormantThreshold(double dormantThreshold) { this.dormantThreshold = dormantThreshold; }
        public double getDecayingThreshold() { return decayingThreshold; }
        public void setDecayingThreshold(double decayingThreshold) { this.decayingThreshold = decayingThreshold; }
        public double getPurgeThreshold() { return purgeThreshold; }
        public void setPurgeThreshold(double purgeThreshold) { this.purgeThreshold = purgeThreshold; }
        public int getDecayBatchSize() { return decayBatchSize; }
        public void setDecayBatchSize(int decayBatchSize) { this.decayBatchSize = decayBatchSize; }
        public long getDecayLockLeaseSeconds() { return decayLockLeaseSeconds; }
        public void setDecayLockLeaseSeconds(long decayLockLeaseSeconds) { this.decayLockLeaseSeconds = decayLockLeaseSeconds; }
    }

    public static class XxlJob {
        /** 是否启用 XXL-Job 执行器（false 时使用本地 @Scheduled 兜底调度） */
        private boolean enabled = false;
        private String adminAddresses = "http://localhost:18085/xxl-job-admin";
        private String appName = "memory-worker";
        private int port = 9999;
        /** 显式执行器地址（空 = 自动注册）。容器内 Admin 需回连宿主机时配置 host.docker.internal */
        private String address = "";
        /** 与调度中心一致的 accessToken */
        private String accessToken = "default_token";
        /** 本地兜底调度间隔（毫秒），0 = 禁用 */
        private long localFallbackIntervalMs = 300000;

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public String getAdminAddresses() { return adminAddresses; }
        public void setAdminAddresses(String adminAddresses) { this.adminAddresses = adminAddresses; }
        public String getAppName() { return appName; }
        public void setAppName(String appName) { this.appName = appName; }
        public int getPort() { return port; }
        public void setPort(int port) { this.port = port; }
        public String getAddress() { return address; }
        public void setAddress(String address) { this.address = address; }
        public String getAccessToken() { return accessToken; }
        public void setAccessToken(String accessToken) { this.accessToken = accessToken; }
        public long getLocalFallbackIntervalMs() { return localFallbackIntervalMs; }
        public void setLocalFallbackIntervalMs(long localFallbackIntervalMs) { this.localFallbackIntervalMs = localFallbackIntervalMs; }
    }

    public static class Embedding {
        /** 向量维度，必须与 Python /embed 返回的模型维度一致（DashScope text-embedding-v3=1024） */
        private int dimensions = 1024;

        public int getDimensions() { return dimensions; }
        public void setDimensions(int dimensions) { this.dimensions = dimensions; }
    }

    public static class Ai {
        /** Python AI 服务地址（内网） */
        private String baseUrl = "http://localhost:8100";
        /** 调用超时（毫秒） */
        private int timeoutMs = 30000;

        public String getBaseUrl() { return baseUrl; }
        public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }
        public int getTimeoutMs() { return timeoutMs; }
        public void setTimeoutMs(int timeoutMs) { this.timeoutMs = timeoutMs; }
    }

    public static class Security {
        /** JWT 签名密钥，生产环境必须通过 SECRET_KEY 提供（>=32 字节） */
        private String jwtSecret = "dev-only-secret-key-please-change-in-production-0123456789";
        private long jwtTtlMinutes = 720;
        private String adminUsername = "admin";
        private String adminPassword = "admin_password";
        /** 开发环境默认服务面 API Key，生产环境必须覆盖 */
        private String serviceApiKey = "mk_dev_api_key_change_me";

        public String getJwtSecret() { return jwtSecret; }
        public void setJwtSecret(String jwtSecret) { this.jwtSecret = jwtSecret; }
        public long getJwtTtlMinutes() { return jwtTtlMinutes; }
        public void setJwtTtlMinutes(long jwtTtlMinutes) { this.jwtTtlMinutes = jwtTtlMinutes; }
        public String getAdminUsername() { return adminUsername; }
        public void setAdminUsername(String adminUsername) { this.adminUsername = adminUsername; }
        public String getAdminPassword() { return adminPassword; }
        public void setAdminPassword(String adminPassword) { this.adminPassword = adminPassword; }
        public String getServiceApiKey() { return serviceApiKey; }
        public void setServiceApiKey(String serviceApiKey) { this.serviceApiKey = serviceApiKey; }
    }
}
