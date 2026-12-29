package com.agentplatform.app.segment;

import com.agentplatform.marketing.guard.ValidationError;
import com.agentplatform.marketing.tag.TagCatalog;
import com.agentplatform.marketing.tag.TagDefinition;
import com.agentplatform.marketing.tag.TagType;

import java.util.List;

/** 圈选 Agent 的提示词构造：标签目录与 DSL 规范直接从领域内核生成，避免提示词与代码漂移。 */
public final class SegmentPromptBuilder {

    private static final String OPERATOR_MATRIX = """
            ## 操作符兼容矩阵
            - ENUM: EQ, NEQ, IN, NOT_IN（IN / NOT_IN 的取值为非空字符串数组）
            - NUMBER: EQ, NEQ, GT, GTE, LT, LTE, BETWEEN（BETWEEN 的取值为 [下限, 上限]，闭区间）
            - BOOLEAN: EQ, NEQ（取值为 true / false）
            - STRING_SET: CONTAINS, NOT_CONTAINS（取值为单个字符串）
            """;

    private static final String OUTPUT_EXAMPLE = """
            ## 输出示例
            {"version":"1.0","logic":"AND","conditions":[{"tag":"user.city","op":"IN","value":["杭州","南京"]},{"tag":"user.age","op":"BETWEEN","value":[25,35]}],"excludes":[{"tag":"consent.marketing_opt_out","op":"EQ","value":true}],"maxReach":5000}
            """;

    public String systemPrompt() {
        StringBuilder sb = new StringBuilder();
        sb.append("""
                你是一名营销人群圈选助手，负责把运营人员的自然语言需求转换为符合「人群圈选 DSL v1.0」的 JSON 配置。

                ## 任务要求
                1. 只能使用下方标签目录中列出的标签，禁止编造标签名。
                2. 严格按标签口径翻译需求，例如：“近30天浏览过母婴” -> behavior.browse_category_30d CONTAINS "母婴"；“没下单” -> order.paid_order_count_7d EQ 0；“排除近7天领过券的” -> excludes 中 coupon.claimed_7d GT 0。
                3. 同一个标签在 conditions 与 excludes 中合计只能出现一次（语义相反时请合并为单个条件，例如“未领券”直接用 EQ 0）。
                4. 除非用户明确表示不需要，否则在 excludes 中加入 {"tag":"consent.marketing_opt_out","op":"EQ","value":true}，排除已退订营销触达的用户。
                5. 用户给出触达上限时写入 maxReach；未给出时请根据语义合理设置或留空，不得超过 1000000 且必须为正整数。
                6. 只输出一个 JSON 对象，不要输出 markdown 代码块围栏、解释或任何多余文字。

                ## DSL 结构
                {"version":"1.0","logic":"AND 或 OR","conditions":[Condition...],"excludes":[Condition...]（可选）,"maxReach":整数（可选）}
                Condition 形如 {"tag":"标签名","op":"操作符","value":取值}

                """);
        sb.append(OPERATOR_MATRIX).append('\n');
        sb.append("## 标签目录（只能使用以下标签）\n");
        sb.append("| 标签 | 类型 | 口径 | 允许取值/范围 |\n");
        sb.append("|---|---|---|---|\n");
        for (TagDefinition tag : TagCatalog.all()) {
            if (!tag.queryable()) {
                continue;
            }
            sb.append("| ").append(tag.name())
                    .append(" | ").append(tag.type())
                    .append(" | ").append(tag.description())
                    .append(" | ").append(formatConstraint(tag))
                    .append(" |\n");
        }
        sb.append('\n').append(OUTPUT_EXAMPLE);
        return sb.toString();
    }

    public String firstUserMessage(String query) {
        return "请将以下营销圈选需求转换为 DSL：\n" + query;
    }

    /**
     * 构造自修复反馈消息：把解析错误或确定性校验错误原样回传给模型。
     */
    public String repairMessage(String parseError, List<ValidationError> validationErrors) {
        StringBuilder sb = new StringBuilder("上一次输出未通过校验，需要修正：\n");
        if (parseError != null && !parseError.isBlank()) {
            sb.append("- 解析失败: ").append(parseError).append('\n');
        }
        if (validationErrors != null) {
            for (ValidationError error : validationErrors) {
                sb.append("- ").append(error.code())
                        .append(" @ ").append(error.path())
                        .append(": ").append(error.message()).append('\n');
            }
        }
        sb.append("请逐条修正以上问题，重新输出修正后的完整 DSL JSON 对象（只输出 JSON，不要输出 markdown 代码块或解释）。");
        return sb.toString();
    }

    private static String formatConstraint(TagDefinition tag) {
        if (tag.type() == TagType.NUMBER) {
            return "[" + formatNumber(tag.min()) + ", " + formatNumber(tag.max()) + "]";
        }
        if (tag.type() == TagType.BOOLEAN) {
            return "true / false";
        }
        return String.join(" / ", tag.allowedValues());
    }

    private static String formatNumber(Double value) {
        if (value == null) {
            return "-∞";
        }
        if (value == Math.rint(value)) {
            return String.valueOf(value.longValue());
        }
        return String.valueOf(value);
    }
}
