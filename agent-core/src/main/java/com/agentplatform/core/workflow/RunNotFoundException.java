package com.agentplatform.core.workflow;

/** 指定的工作流运行记录不存在。 */
public class RunNotFoundException extends WorkflowException {

    public RunNotFoundException(String message) {
        super(message);
    }
}
