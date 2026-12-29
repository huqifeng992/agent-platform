package com.agentplatform.core.model;

/**
 * OpenAI 兼容协议（DeepSeek / 通义千问兼容模式 / OpenAI / Ollama 等）的模型配置。
 */
public record LlmConfig(
        String baseUrl,
        String apiKey,
        String modelName,
        double temperature,
        int maxTokens,
        int timeoutSeconds,
        int maxRetries
) {
}
