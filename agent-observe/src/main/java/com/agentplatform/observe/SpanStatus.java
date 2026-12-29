package com.agentplatform.observe;

/** Trace Span 状态。 */
public enum SpanStatus {
    OK,
    FAILED,
    /** 节点已执行并让工作流进入等待（如 HITL 人工审批）。 */
    WAITING
}
