package com.memkeep.app.ai;

import com.memkeep.app.exception.AiServiceUnavailableException;
import com.memkeep.auth.config.AppProperties;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.http.client.SimpleClientHttpRequestFactory;

import java.time.Duration;

/**
 * Python AI 服务客户端（/embed、/extract）。
 * Resilience4j 熔断 + 重试；不可用时抛出 AiServiceUnavailableException，
 * 由调用方降级（抽取任务进入 RETRY_PENDING，检索跳过向量路）。
 */
@Service
public class AiServiceClient {

    private static final Logger log = LoggerFactory.getLogger(AiServiceClient.class);

    private final RestClient restClient;

    public AiServiceClient(AppProperties props) {
        // 注意：Spring 6.1.x 的 JdkClientHttpRequestFactory + JDK HttpClient 组合存在请求体丢失问题，
        // 经最小复现验证，改用 SimpleClientHttpRequestFactory（HttpURLConnection）
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setReadTimeout(Duration.ofMillis(props.getAi().getTimeoutMs()));
        factory.setConnectTimeout(Duration.ofSeconds(5));
        this.restClient = RestClient.builder()
                .baseUrl(props.getAi().getBaseUrl())
                .requestFactory(factory)
                .build();
    }

    @Retry(name = "aiService")
    @CircuitBreaker(name = "aiService", fallbackMethod = "extractFallback")
    public ExtractResponse extract(ExtractRequest request) {
        log.debug("调用 AI 服务 /extract");
        ExtractResponse resp = restClient.post()
                .uri("/extract")
                .contentType(MediaType.APPLICATION_JSON)
                .body(request)
                .retrieve()
                .body(ExtractResponse.class);
        if (resp == null) {
            throw new IllegalStateException("AI 服务 /extract 返回空响应");
        }
        return resp;
    }

    private ExtractResponse extractFallback(ExtractRequest request, Throwable t) {
        log.warn("AI 服务 /extract 熔断降级: {}", t.getMessage());
        throw new AiServiceUnavailableException("AI 服务不可用：" + t.getMessage(), t);
    }

    @Retry(name = "aiService")
    @CircuitBreaker(name = "aiService", fallbackMethod = "embedFallback")
    public EmbedResponse embed(EmbedRequest request) {
        log.debug("调用 AI 服务 /embed");
        EmbedResponse resp = restClient.post()
                .uri("/embed")
                .contentType(MediaType.APPLICATION_JSON)
                .body(request)
                .retrieve()
                .body(EmbedResponse.class);
        if (resp == null) {
            throw new IllegalStateException("AI 服务 /embed 返回空响应");
        }
        return resp;
    }

    private EmbedResponse embedFallback(EmbedRequest request, Throwable t) {
        log.warn("AI 服务 /embed 熔断降级: {}", t.getMessage());
        throw new AiServiceUnavailableException("AI 服务不可用：" + t.getMessage(), t);
    }

    @Retry(name = "aiService")
    @CircuitBreaker(name = "aiService", fallbackMethod = "graphragFallback")
    public ExtractResponse graphrag(GraphRagRequest request) {
        log.debug("调用 AI 服务 /graphrag");
        ExtractResponse resp = restClient.post()
                .uri("/graphrag")
                .contentType(MediaType.APPLICATION_JSON)
                .body(request)
                .retrieve()
                .body(ExtractResponse.class);
        if (resp == null) {
            throw new IllegalStateException("AI 服务 /graphrag 返回空响应");
        }
        return resp;
    }

    private ExtractResponse graphragFallback(GraphRagRequest request, Throwable t) {
        log.warn("AI 服务 /graphrag 熔断降级: {}", t.getMessage());
        throw new AiServiceUnavailableException("AI 服务不可用：" + t.getMessage(), t);
    }
}
