package com.agentplatform.app.segment;

import com.agentplatform.core.model.ChatMessage;
import com.agentplatform.core.model.ChatRole;
import com.agentplatform.marketing.data.SyntheticDataGenerator;
import com.agentplatform.marketing.data.SyntheticUser;
import com.agentplatform.marketing.guard.ValidationError;
import com.agentplatform.marketing.guard.ValidationErrorCode;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SegmentAgentTest {

    private static final String VALID_DSL = """
            {"version":"1.0","logic":"AND","conditions":[
              {"tag":"user.gender","op":"EQ","value":"F"},
              {"tag":"user.city","op":"EQ","value":"上海"},
              {"tag":"behavior.browse_category_30d","op":"CONTAINS","value":"母婴"},
              {"tag":"order.paid_order_count_7d","op":"EQ","value":0},
              {"tag":"coupon.claimed_7d","op":"EQ","value":0}
            ],"maxReach":100000}
            """;

    private static final String INVALID_DSL = VALID_DSL.replace("\"value\":\"F\"", "\"value\":\"女\"");

    private static final String QUERY = "近30天浏览过母婴、还没下单的上海女性，排除近7天领过券的";

    private static final List<SyntheticUser> DATASET = new SyntheticDataGenerator().generate(5_000, 42L);

    private static SegmentAgent agent(ScriptedModelGateway gateway, int maxAttempts, int sampleSize) {
        return SegmentAgent.create(gateway, DATASET, maxAttempts, sampleSize);
    }

    @Test
    void succeedsOnFirstAttemptAndEstimates() {
        ScriptedModelGateway gateway = new ScriptedModelGateway().thenRespond(VALID_DSL);

        SegmentAgentResult result = agent(gateway, 3, 5).generate(QUERY);

        assertThat(result.success()).isTrue();
        assertThat(result.failureReason()).isEqualTo(FailureReason.NONE);
        assertThat(result.dsl()).isNotNull();
        assertThat(result.dsl().conditions()).hasSize(5);
        assertThat(result.attemptCount()).isEqualTo(1);
        assertThat(result.attempts().get(0).valid()).isTrue();
        assertThat(result.estimate()).isNotNull();
        assertThat(result.estimate().matchedCount()).isPositive();
        assertThat(result.estimate().sample()).hasSize(5);
        assertThat(result.modelName()).isEqualTo("scripted-model");
        assertThat(result.totalInputTokens()).isEqualTo(100);
        assertThat(result.totalOutputTokens()).isEqualTo(50);
        assertThat(gateway.calls()).hasSize(1);
    }

    @Test
    void stripsMarkdownFenceFromModelOutput() {
        ScriptedModelGateway gateway = new ScriptedModelGateway()
                .thenRespond("```json\n" + VALID_DSL + "\n```");

        SegmentAgentResult result = agent(gateway, 3, 5).generate(QUERY);

        assertThat(result.success()).isTrue();
        assertThat(result.attempts().get(0).extractedJson()).startsWith("{\"version\"");
    }

    @Test
    void repairsAfterValidationErrorsUsingFeedback() {
        ScriptedModelGateway gateway = new ScriptedModelGateway()
                .thenRespond(INVALID_DSL)
                .thenRespond(VALID_DSL);

        SegmentAgentResult result = agent(gateway, 3, 5).generate(QUERY);

        assertThat(result.success()).isTrue();
        assertThat(result.attemptCount()).isEqualTo(2);
        SegmentAttempt first = result.attempts().get(0);
        SegmentAttempt second = result.attempts().get(1);
        assertThat(first.valid()).isFalse();
        assertThat(first.parseError()).isNull();
        assertThat(first.validationErrors()).extracting(ValidationError::code)
                .containsExactly(ValidationErrorCode.VALUE_NOT_ALLOWED);
        assertThat(second.valid()).isTrue();
        assertThat(result.totalInputTokens()).isEqualTo(200);
        assertThat(result.totalOutputTokens()).isEqualTo(100);

        // 第二次调用上下文：system + user + 上一次 assistant 输出 + 修复反馈
        List<ChatMessage> secondCall = gateway.calls().get(1);
        assertThat(secondCall).hasSize(4);
        assertThat(secondCall.get(0).role()).isEqualTo(ChatRole.SYSTEM);
        assertThat(secondCall.get(1).role()).isEqualTo(ChatRole.USER);
        assertThat(secondCall.get(2).role()).isEqualTo(ChatRole.ASSISTANT);
        assertThat(secondCall.get(2).content()).isEqualTo(INVALID_DSL);
        assertThat(secondCall.get(3).role()).isEqualTo(ChatRole.USER);
        assertThat(secondCall.get(3).content())
                .contains("VALUE_NOT_ALLOWED @ conditions[0].value")
                .contains("conditions[0].value");
    }

    @Test
    void repairsAfterParseError() {
        ScriptedModelGateway gateway = new ScriptedModelGateway()
                .thenRespond("抱歉，我需要更多信息")
                .thenRespond(VALID_DSL);

        SegmentAgentResult result = agent(gateway, 3, 5).generate(QUERY);

        assertThat(result.success()).isTrue();
        assertThat(result.attemptCount()).isEqualTo(2);
        assertThat(result.attempts().get(0).parseError()).isNotBlank();
        assertThat(result.attempts().get(0).validationErrors()).isEmpty();
        String repairMessage = gateway.calls().get(1).get(3).content();
        assertThat(repairMessage).contains("解析失败");
    }

    @Test
    void failsWithValidationFailedAfterMaxAttempts() {
        ScriptedModelGateway gateway = new ScriptedModelGateway()
                .thenRespond(INVALID_DSL)
                .thenRespond(INVALID_DSL);

        SegmentAgentResult result = agent(gateway, 2, 5).generate(QUERY);

        assertThat(result.success()).isFalse();
        assertThat(result.failureReason()).isEqualTo(FailureReason.VALIDATION_FAILED);
        assertThat(result.estimate()).isNull();
        assertThat(result.dsl()).isNull();
        assertThat(result.errorMessage()).contains("最大尝试次数 2");
        assertThat(result.attemptCount()).isEqualTo(2);
        assertThat(gateway.calls()).hasSize(2);
    }

    @Test
    void failsWithParseErrorAfterMaxAttempts() {
        ScriptedModelGateway gateway = new ScriptedModelGateway()
                .thenRespond("not json")
                .thenRespond("still not json");

        SegmentAgentResult result = agent(gateway, 2, 5).generate(QUERY);

        assertThat(result.success()).isFalse();
        assertThat(result.failureReason()).isEqualTo(FailureReason.PARSE_ERROR);
        assertThat(result.errorMessage()).contains("无法解析");
        assertThat(result.attemptCount()).isEqualTo(2);
    }

    @Test
    void stopsImmediatelyOnModelError() {
        ScriptedModelGateway gateway = new ScriptedModelGateway().thenFail("401 Unauthorized");

        SegmentAgentResult result = agent(gateway, 3, 5).generate(QUERY);

        assertThat(result.success()).isFalse();
        assertThat(result.failureReason()).isEqualTo(FailureReason.MODEL_ERROR);
        assertThat(result.errorMessage()).contains("401 Unauthorized");
        assertThat(result.attempts()).isEmpty();
        assertThat(result.estimate()).isNull();
        assertThat(gateway.calls()).hasSize(1);
    }

    @Test
    void keepsPreviousAttemptsWhenModelFailsDuringRepair() {
        ScriptedModelGateway gateway = new ScriptedModelGateway()
                .thenRespond(INVALID_DSL)
                .thenFail("timeout");

        SegmentAgentResult result = agent(gateway, 3, 5).generate(QUERY);

        assertThat(result.success()).isFalse();
        assertThat(result.failureReason()).isEqualTo(FailureReason.MODEL_ERROR);
        assertThat(result.attemptCount()).isEqualTo(1);
        assertThat(result.totalInputTokens()).isEqualTo(100);
    }

    @Test
    void succeedsOnThirdAttemptWithSampleSizeRespected() {
        ScriptedModelGateway gateway = new ScriptedModelGateway()
                .thenRespond("bad json")
                .thenRespond(INVALID_DSL)
                .thenRespond(VALID_DSL);

        SegmentAgentResult result = agent(gateway, 3, 2).generate(QUERY);

        assertThat(result.success()).isTrue();
        assertThat(result.attemptCount()).isEqualTo(3);
        assertThat(result.estimate().sample()).hasSize(2);
        assertThat(gateway.calls()).hasSize(3);
    }

    @Test
    void everyCallCarriesSystemPromptWithTagCatalog() {
        ScriptedModelGateway gateway = new ScriptedModelGateway().thenRespond(VALID_DSL);

        agent(gateway, 1, 5).generate(QUERY);

        ChatMessage system = gateway.calls().get(0).get(0);
        assertThat(system.role()).isEqualTo(ChatRole.SYSTEM);
        assertThat(system.content()).contains("behavior.browse_category_30d").contains("user.gender");
        assertThat(gateway.calls().get(0).get(1).content()).contains(QUERY);
    }

    @Test
    void rejectsBlankQuery() {
        ScriptedModelGateway gateway = new ScriptedModelGateway();

        assertThatThrownBy(() -> agent(gateway, 3, 5).generate("  "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(gateway.calls()).isEmpty();
    }

    @Test
    void rejectsInvalidConfiguration() {
        ScriptedModelGateway gateway = new ScriptedModelGateway();

        assertThatThrownBy(() -> SegmentAgent.create(gateway, DATASET, 0, 5))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SegmentAgent.create(gateway, DATASET, 3, -1))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
