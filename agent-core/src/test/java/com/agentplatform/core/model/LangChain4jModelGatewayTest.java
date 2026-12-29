package com.agentplatform.core.model;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.output.TokenUsage;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LangChain4jModelGatewayTest {

    @Test
    void convertsMessagesAndReadsUsageAndModelName() {
        List<dev.langchain4j.data.message.ChatMessage> captured = new ArrayList<>();
        ChatModel fakeModel = new ChatModel() {
            @Override
            public ChatResponse chat(ChatRequest request) {
                captured.addAll(request.messages());
                return ChatResponse.builder()
                        .aiMessage(AiMessage.from("hello from fake"))
                        .tokenUsage(new TokenUsage(11, 7))
                        .modelName("fake-model-x")
                        .build();
            }
        };
        LangChain4jModelGateway gateway = LangChain4jModelGateway.of(fakeModel, "configured-model");

        ModelResponse response = gateway.chat(List.of(
                ChatMessage.system("sys"),
                ChatMessage.user("hi"),
                ChatMessage.assistant("previous"),
                ChatMessage.user("again")));

        assertThat(captured).hasSize(4);
        assertThat(captured.get(0)).isInstanceOf(SystemMessage.class);
        assertThat(((SystemMessage) captured.get(0)).text()).isEqualTo("sys");
        assertThat(captured.get(1)).isInstanceOf(UserMessage.class);
        assertThat(((UserMessage) captured.get(1)).singleText()).isEqualTo("hi");
        assertThat(captured.get(2)).isInstanceOf(AiMessage.class);
        assertThat(((AiMessage) captured.get(2)).text()).isEqualTo("previous");
        assertThat(captured.get(3)).isInstanceOf(UserMessage.class);

        assertThat(response.content()).isEqualTo("hello from fake");
        assertThat(response.inputTokens()).isEqualTo(11);
        assertThat(response.outputTokens()).isEqualTo(7);
        assertThat(response.modelName()).isEqualTo("fake-model-x");
        assertThat(response.latencyMs()).isGreaterThanOrEqualTo(0);
    }

    @Test
    void fallsBackToConfiguredModelAndZeroTokensWhenResponseOmitsThem() {
        ChatModel fakeModel = new ChatModel() {
            @Override
            public ChatResponse chat(ChatRequest request) {
                return ChatResponse.builder()
                        .aiMessage(AiMessage.from("ok"))
                        .build();
            }
        };
        LangChain4jModelGateway gateway = LangChain4jModelGateway.of(fakeModel, "configured-model");

        ModelResponse response = gateway.chat(List.of(ChatMessage.user("hi")));

        assertThat(response.modelName()).isEqualTo("configured-model");
        assertThat(response.inputTokens()).isZero();
        assertThat(response.outputTokens()).isZero();
    }

    @Test
    void wrapsModelFailuresIntoModelCallException() {
        ChatModel failingModel = new ChatModel() {
            @Override
            public ChatResponse chat(ChatRequest request) {
                throw new IllegalStateException("boom");
            }
        };
        LangChain4jModelGateway gateway = LangChain4jModelGateway.of(failingModel, "m");

        assertThatThrownBy(() -> gateway.chat(List.of(ChatMessage.user("hi"))))
                .isInstanceOf(ModelCallException.class)
                .hasMessageContaining("boom");
    }

    @Test
    void failsFastWhenApiKeyIsMissing() {
        LlmConfig config = new LlmConfig("https://example.invalid/v1", "  ", "some-model", 0.0, 512, 30, 1);

        assertThatThrownBy(() -> LangChain4jModelGateway.from(config))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("LLM_API_KEY");
    }

    @Test
    void buildsGatewayFromConfigWithoutNetworkCall() {
        LlmConfig config = new LlmConfig("https://example.invalid/v1", "test-key", "some-model", 0.0, 512, 30, 1);

        LangChain4jModelGateway gateway = LangChain4jModelGateway.from(config);

        assertThat(gateway.modelName()).isEqualTo("some-model");
    }
}
