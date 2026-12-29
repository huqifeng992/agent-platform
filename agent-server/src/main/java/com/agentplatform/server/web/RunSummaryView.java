package com.agentplatform.server.web;

import com.agentplatform.core.workflow.WorkflowRun;

/** 工作流运行列表项 API 视图。 */
public record RunSummaryView(
        String runId,
        String workflowName,
        String status,
        String query,
        int spanCount,
        int totalInputTokens,
        int totalOutputTokens,
        long createdAt,
        long updatedAt
) {
    public static RunSummaryView from(WorkflowRun run) {
        Object query = run.context().get("query");
        return new RunSummaryView(
                run.runId(),
                run.workflowName(),
                run.status().name(),
                query == null ? null : String.valueOf(query),
                run.spans().size(),
                run.totalInputTokens(),
                run.totalOutputTokens(),
                run.createdAt(),
                run.updatedAt());
    }
}
