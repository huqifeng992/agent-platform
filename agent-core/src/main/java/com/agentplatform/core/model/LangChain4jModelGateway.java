package com.agentplatform.core.model;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.openai.OpenAiChatModel;
import dev.langchain4j.model.output.TokenUsage;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

/** 基于 LangChain4j 的模型网关实现，走 OpenAI 兼容协议，可切换 DeepSeek / Qwen / OpenAI / Ollama。 */
public final class LangChain4jModelGateway implements ModelGateway {

    private final ChatModel chatModel;
    private final String modelName;

    private LangChain4jModelGateway(ChatModel chatModel, String modelName) {
        this.chatModel = Objects.requireNonNull(chatModel, "chatModel");
        this.modelName = Objects.requireNonNull(modelName, "modelName");
    }

    /** 根据配置构建网关；API Key 缺失时快速失败并给出可操作的提示。 */
    public static LangChain4jModelGateway from(LlmConfig config) {
        Objects.requireNonNull(config, "config");
        if (config.apiKey() == null || config.apiKey().isBlank()) {
            throw new IllegalArgumentException(
                    "LLM API Key 未配置：请设置环境变量 LLM_API_KEY（离线演示可设置 LLM_PROVIDER=fake）");
        }
        OpenAiChatModel model = OpenAiChatModel.builder()
                .baseUrl(config.baseUrl())
                .apiKey(config.apiKey())
                .modelName(config.modelName())
                .temperature(config.temperature())
                .maxTokens(config.maxTokens() > 0 ? config.maxTokens() : null)
                .timeout(Duration.ofSeconds(Math.max(1, config.timeoutSeconds())))
                .maxRetries(Math.max(0, config.maxRetries()))
                .logRequests(false)
                .logResponses(false)
                .build();
        return new LangChain4jModelGateway(model, config.modelName());
    }

    /** 直接传入自定义 ChatModel（测试或特殊接入场景）。 */
    public static LangChain4jModelGateway of(ChatModel chatModel, String modelName) {
        return new LangChain4jModelGateway(chatModel, modelName);
    }

    @Override
    public ModelResponse chat(List<ChatMessage> messages) {
        Objects.requireNonNull(messages, "messages");
        List<dev.langchain4j.data.message.ChatMessage> lcMessages = messages.stream()
                .map(LangChain4jModelGateway::toLangChainMessage)
                .toList();
        long startNanos = System.nanoTime();
        try {
            ChatResponse response = chatModel.chat(lcMessages);
            long latencyMs = (System.nanoTime() - startNanos) / 1_000_000;
            String content = response.aiMessage() == null || response.aiMessage().text() == null
                    ? "" : response.aiMessage().text();
            TokenUsage usage = response.tokenUsage();
            int inputTokens = usage == null || usage.inputTokenCount() == null ? 0 : usage.inputTokenCount();
            int outputTokens = usage == null || usage.outputTokenCount() == null ? 0 : usage.outputTokenCount();
            String responseModel = response.modelName() == null || response.modelName().isBlank()
                    ? modelName : response.modelName();
            return new ModelResponse(content, inputTokens, outputTokens, responseModel, latencyMs);
        } catch (RuntimeException e) {
            throw new ModelCallException("模型调用失败: " + e.getMessage(), e);
        }
    }

    @Override
    public String modelName() {
        return modelName;
    }

    private static dev.langchain4j.data.message.ChatMessage toLangChainMessage(ChatMessage message) {
        return switch (message.role()) {
            case SYSTEM -> SystemMessage.from(message.content());
            case USER -> UserMessage.from(message.content());
            case ASSISTANT -> AiMessage.from(message.content());
        };
    }
}
