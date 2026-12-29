package com.agentplatform.core.workflow;

/** 节点执行结果类型。 */
public enum NodeOutcome {
    /** 继续执行下一个节点。 */
    CONTINUE,
    /** 暂停并等待人工审批（HITL）。 */
    WAIT_APPROVAL,
    /** 节点判定失败，终止工作流。 */
    FAIL
}
