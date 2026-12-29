package com.agentplatform.app.segment;

import com.agentplatform.marketing.guard.ValidationError;
import com.agentplatform.marketing.guard.ValidationErrorCode;
import com.agentplatform.marketing.tag.TagCatalog;
import com.agentplatform.marketing.tag.TagDefinition;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SegmentPromptBuilderTest {

    private final SegmentPromptBuilder builder = new SegmentPromptBuilder();

    @Test
    void systemPromptListsEveryQueryableTagAndNeverSensitiveTags() {
        String prompt = builder.systemPrompt();

        for (TagDefinition tag : TagCatalog.all()) {
            if (tag.queryable()) {
                assertThat(prompt).contains(tag.name());
                assertThat(prompt).contains(tag.description());
            }
        }
        assertThat(prompt).doesNotContain("risk.blacklist");
    }

    @Test
    void systemPromptContainsDslSchemaAndOperatorMatrix() {
        String prompt = builder.systemPrompt();

        assertThat(prompt)
                .contains("\"version\":\"1.0\"")
                .contains("AND 或 OR")
                .contains("ENUM: EQ, NEQ, IN, NOT_IN")
                .contains("NUMBER: EQ, NEQ, GT, GTE, LT, LTE, BETWEEN")
                .contains("BOOLEAN: EQ, NEQ")
                .contains("STRING_SET: CONTAINS, NOT_CONTAINS")
                .contains("maxReach")
                .contains("1000000")
                .contains("[18, 65]")
                .contains("F / M / UNKNOWN")
                .contains("不要输出 markdown 代码块");
    }

    @Test
    void firstUserMessageContainsRawQuery() {
        assertThat(builder.firstUserMessage("上海女性用户"))
                .isEqualTo("请将以下营销圈选需求转换为 DSL：\n上海女性用户");
    }

    @Test
    void repairMessageFormatsValidationErrors() {
        String message = builder.repairMessage(null, List.of(
                new ValidationError(ValidationErrorCode.VALUE_NOT_ALLOWED, "conditions[0].value", "取值 [女] 不在允许枚举内"),
                new ValidationError(ValidationErrorCode.UNKNOWN_TAG, "conditions[1].tag", "标签不存在: user.x")));

        assertThat(message)
                .contains("VALUE_NOT_ALLOWED @ conditions[0].value: 取值 [女] 不在允许枚举内")
                .contains("UNKNOWN_TAG @ conditions[1].tag: 标签不存在: user.x")
                .contains("重新输出修正后的完整 DSL JSON");
    }

    @Test
    void repairMessageFormatsParseError() {
        String message = builder.repairMessage("DSL JSON 解析失败: Unrecognized token 'oops'", List.of());

        assertThat(message)
                .contains("解析失败: DSL JSON 解析失败: Unrecognized token 'oops'")
                .contains("重新输出修正后的完整 DSL JSON");
    }
}
