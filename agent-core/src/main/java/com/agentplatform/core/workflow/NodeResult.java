package com.agentplatform.core.workflow;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * 节点执行结果。
 *
 * @param outcome    结果类型
 * @param approval   等待审批时的审批载荷；否则为 null
 * @param message    失败说明；否则为 null
 * @param attributes 写入 Trace Span 的属性（如 model、inputTokens、outputTokens、tool 等，运行时还会累计 token）
 */
public record NodeResult(
        NodeOutcome outcome,
        PendingApproval approval,
        String message,
        Map<String, Object> attributes
) {
    public NodeResult {
        Objects.requireNonNull(outcome, "outcome");
        attributes = attributes == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(attributes));
        if (outcome == NodeOutcome.WAIT_APPROVAL && approval == null) {
            throw new IllegalArgumentException("WAIT_APPROVAL 结果必须携带 PendingApproval");
        }
        if (outcome == NodeOutcome.FAIL && (message == null || message.isBlank())) {
            throw new IllegalArgumentException("FAIL 结果必须携带失败说明");
        }
    }

    public static NodeResult proceed() {
        return new NodeResult(NodeOutcome.CONTINUE, null, null, Map.of());
    }

    public static NodeResult proceed(Map<String, Object> attributes) {
        return new NodeResult(NodeOutcome.CONTINUE, null, null, attributes);
    }

    public static NodeResult waitApproval(PendingApproval approval, Map<String, Object> attributes) {
        return new NodeResult(NodeOutcome.WAIT_APPROVAL, approval, null, attributes);
    }

    public static NodeResult fail(String message) {
        return new NodeResult(NodeOutcome.FAIL, null, message, Map.of());
    }

    public static NodeResult fail(String message, Map<String, Object> attributes) {
        return new NodeResult(NodeOutcome.FAIL, null, message, attributes);
    }
}
