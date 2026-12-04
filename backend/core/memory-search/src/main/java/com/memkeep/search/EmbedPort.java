package com.memkeep.search;

/**
 * Embedding 端口：memory-search 与 memory-app 的 AI 客户端解耦。
 * 实现位于 memory-app（复用 AiServiceClient 的熔断/重试）；
 * AI 服务不可用时实现方抛出异常，检索侧据此跳过向量路。
 */
public interface EmbedPort {

    /** 计算文本向量，AI 服务不可用时抛出运行时异常 */
    float[] embed(String text);
}
