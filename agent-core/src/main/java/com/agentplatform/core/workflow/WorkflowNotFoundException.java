package com.agentplatform.core.workflow;

/** 指定的工作流定义不存在。 */
public class WorkflowNotFoundException extends WorkflowException {

    public WorkflowNotFoundException(String message) {
        super(message);
    }
}
