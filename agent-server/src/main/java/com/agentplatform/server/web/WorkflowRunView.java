package com.agentplatform.server.web;

import com.agentplatform.core.workflow.PendingApproval;
import com.agentplatform.core.workflow.WorkflowRun;
import com.agentplatform.observe.TraceSpan;

import java.util.List;
import java.util.Map;

/** 工作流运行详情 API 视图。 */
public record WorkflowRunView(
        String runId,
        String workflowName,
        String status,
        String query,
        Map<String, Object> context,
        PendingApproval pendingApproval,
        List<TraceSpan> spans,
        String errorMessage,
        int totalInputTokens,
        int totalOutputTokens,
        long createdAt,
        long updatedAt
) {
    public static WorkflowRunView from(WorkflowRun run) {
        Object query = run.context().get("query");
        return new WorkflowRunView(
                run.runId(),
                run.workflowName(),
                run.status().name(),
                query == null ? null : String.valueOf(query),
                run.context(),
                run.pendingApproval(),
                run.spans(),
                run.errorMessage(),
                run.totalInputTokens(),
                run.totalOutputTokens(),
                run.createdAt(),
                run.updatedAt());
    }
}
