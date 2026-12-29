package com.agentplatform.core.workflow;

import com.agentplatform.observe.TraceSpan;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 一次工作流运行的快照（不可变）。
 */
public record WorkflowRun(
        String runId,
        String workflowName,
        WorkflowRunStatus status,
        Map<String, Object> context,
        List<TraceSpan> spans,
        PendingApproval pendingApproval,
        String waitingNodeId,
        String errorMessage,
        int totalInputTokens,
        int totalOutputTokens,
        long createdAt,
        long updatedAt
) {
    public WorkflowRun {
        context = context == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(context));
        spans = spans == null ? List.of() : List.copyOf(spans);
    }

    public boolean isFinished() {
        return status == WorkflowRunStatus.COMPLETED
                || status == WorkflowRunStatus.REJECTED
                || status == WorkflowRunStatus.FAILED;
    }
}
