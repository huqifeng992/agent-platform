package com.agentplatform.core.workflow;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * 待人工审批的请求载荷。
 *
 * @param nodeId      发起审批的节点 ID
 * @param title       审批标题
 * @param summary     一句话摘要
 * @param details     结构化明细（供审批人查看，必须可 JSON 序列化）
 * @param requestedAt 发起时间（epoch millis）
 */
public record PendingApproval(
        String nodeId,
        String title,
        String summary,
        Map<String, Object> details,
        long requestedAt
) {
    public PendingApproval {
        Objects.requireNonNull(nodeId, "nodeId");
        Objects.requireNonNull(title, "title");
        details = details == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(details));
    }
}
