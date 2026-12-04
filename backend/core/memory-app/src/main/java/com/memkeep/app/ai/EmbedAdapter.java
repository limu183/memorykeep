package com.memkeep.app.ai;

import com.memkeep.search.EmbedPort;
import org.springframework.stereotype.Component;

import java.util.List;

/** EmbedPort 适配器：复用 AiServiceClient 的熔断/重试能力 */
@Component
public class EmbedAdapter implements EmbedPort {

    private final AiServiceClient aiServiceClient;

    public EmbedAdapter(AiServiceClient aiServiceClient) {
        this.aiServiceClient = aiServiceClient;
    }

    @Override
    public float[] embed(String text) {
        EmbedResponse resp = aiServiceClient.embed(new EmbedRequest(List.of(text)));
        if (resp.vectors() == null || resp.vectors().isEmpty()) {
            throw new IllegalStateException("AI 服务 /embed 返回空向量");
        }
        return resp.vectors().get(0);
    }
}
