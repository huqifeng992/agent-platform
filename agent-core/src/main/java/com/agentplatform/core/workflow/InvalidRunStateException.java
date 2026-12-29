package com.agentplatform.core.workflow;

/** 运行状态不允许当前操作（例如对非等待审批状态的运行执行审批）。 */
public class InvalidRunStateException extends WorkflowException {

    public InvalidRunStateException(String message) {
        super(message);
    }
}
