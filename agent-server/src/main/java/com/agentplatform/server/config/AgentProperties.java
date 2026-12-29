package com.agentplatform.server.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Agent 服务配置（application.yml 中 agent.*）。
 *
 * @param llm         模型配置
 * @param maxAttempts 单次圈选生成的最大尝试次数（含首次）
 * @param datasetSize 启动时生成的合成用户数量
 * @param seed        合成数据随机种子
 * @param sampleSize  试算结果返回的样本用户数量
 */
@ConfigurationProperties(prefix = "agent")
public record AgentProperties(
        Llm llm,
        int maxAttempts,
        int datasetSize,
        long seed,
        int sampleSize
) {
    public AgentProperties {
        maxAttempts = maxAttempts <= 0 ? 3 : maxAttempts;
        datasetSize = datasetSize <= 0 ? 50_000 : datasetSize;
        sampleSize = sampleSize < 0 ? 5 : sampleSize;
    }

    /**
     * @param provider       openai = OpenAI 兼容协议（DeepSeek / Qwen / OpenAI / Ollama 等）；fake = 离线演示网关
     * @param baseUrl        OpenAI 兼容协议的服务地址
     * @param apiKey         API Key（provider=openai 时必填）
     * @param modelName      模型名
     * @param temperature    采样温度
     * @param maxTokens      最大输出 token
     * @param timeoutSeconds 单次调用超时（秒）
     * @param maxRetries     LangChain4j 内部重试次数
     */
    public record Llm(
            String provider,
            String baseUrl,
            String apiKey,
            String modelName,
            double temperature,
            int maxTokens,
            int timeoutSeconds,
            int maxRetries
    ) {
    }
}
