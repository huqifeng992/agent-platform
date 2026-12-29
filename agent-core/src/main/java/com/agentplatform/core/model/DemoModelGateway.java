package com.agentplatform.core.model;

import java.util.List;

/**
 * 离线演示网关：不调用任何真实模型，按关键词返回内置示例响应。
 *
 * <p>仅用于无 API Key 的本地联调与前端演示（LLM_PROVIDER=fake）：
 * <ul>
 *   <li>含“母婴”的查询：首次故意返回一个把性别写成中文“女”的非法 DSL，收到校验反馈后返回修正版本，用于演示自修复闭环；</li>
 *   <li>含“会员”/“银卡”的查询：返回合法但触达人数会被 maxReach 截断的 DSL；</li>
 *   <li>含“积分”的查询：返回高积分活跃用户 DSL；</li>
 *   <li>其他查询：返回一个通用的合法 DSL。</li>
 * </ul>
 */
public final class DemoModelGateway implements ModelGateway {

    private static final String MODEL_NAME = "demo-scripted";

    private static final String MATERNAL_FIRST_ATTEMPT = """
            {
              "version": "1.0",
              "logic": "AND",
              "conditions": [
                {"tag": "user.gender", "op": "EQ", "value": "女"},
                {"tag": "user.city", "op": "EQ", "value": "上海"},
                {"tag": "behavior.browse_category_30d", "op": "CONTAINS", "value": "母婴"},
                {"tag": "order.paid_order_count_7d", "op": "EQ", "value": 0},
                {"tag": "coupon.claimed_7d", "op": "EQ", "value": 0}
              ],
              "maxReach": 100000
            }
            """;

    private static final String MATERNAL_FIXED = MATERNAL_FIRST_ATTEMPT.replace("\"value\": \"女\"", "\"value\": \"F\"");

    private static final String MEMBER_CAPPED = """
            {
              "version": "1.0",
              "logic": "AND",
              "conditions": [
                {"tag": "user.gender", "op": "EQ", "value": "F"},
                {"tag": "user.member_level", "op": "IN", "value": ["SILVER", "GOLD", "PLATINUM"]},
                {"tag": "consent.marketing_opt_out", "op": "EQ", "value": false}
              ],
              "maxReach": 500
            }
            """;

    private static final String HIGH_POINTS = """
            {
              "version": "1.0",
              "logic": "AND",
              "conditions": [
                {"tag": "loyalty.points", "op": "GTE", "value": 30000},
                {"tag": "app.installed", "op": "EQ", "value": true},
                {"tag": "consent.marketing_opt_out", "op": "EQ", "value": false}
              ],
              "maxReach": 2000
            }
            """;

    private static final String DEFAULT_SEGMENT = """
            {
              "version": "1.0",
              "logic": "AND",
              "conditions": [
                {"tag": "user.gender", "op": "EQ", "value": "F"},
                {"tag": "user.age", "op": "BETWEEN", "value": [25, 40]},
                {"tag": "app.installed", "op": "EQ", "value": true}
              ],
              "maxReach": 1000
            }
            """;

    @Override
    public ModelResponse chat(List<ChatMessage> messages) {
        String firstUserMessage = messages.stream()
                .filter(m -> m.role() == ChatRole.USER)
                .map(ChatMessage::content)
                .findFirst()
                .orElse("");
        boolean repairTurn = messages.stream().anyMatch(m -> m.role() == ChatRole.ASSISTANT);

        String output;
        if (firstUserMessage.contains("母婴")) {
            output = repairTurn ? MATERNAL_FIXED : MATERNAL_FIRST_ATTEMPT;
        } else if (firstUserMessage.contains("会员") || firstUserMessage.contains("银卡")) {
            output = MEMBER_CAPPED;
        } else if (firstUserMessage.contains("积分")) {
            output = HIGH_POINTS;
        } else {
            output = DEFAULT_SEGMENT;
        }

        int inputTokens = messages.stream().mapToInt(m -> m.content().length() / 2).sum();
        int outputTokens = output.length() / 2;
        return new ModelResponse(output, inputTokens, outputTokens, MODEL_NAME, 5L);
    }

    @Override
    public String modelName() {
        return MODEL_NAME;
    }
}
