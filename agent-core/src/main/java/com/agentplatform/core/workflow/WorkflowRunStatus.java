package com.agentplatform.core.workflow;

/** 工作流运行状态。 */
public enum WorkflowRunStatus {
    RUNNING,
    WAITING_APPROVAL,
    COMPLETED,
    REJECTED,
    FAILED
}
