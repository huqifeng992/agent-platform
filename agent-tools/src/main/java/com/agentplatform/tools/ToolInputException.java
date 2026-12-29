package com.agentplatform.tools;

/** 工具入参不符合 Schema 约束（缺少必填参数等）。 */
public class ToolInputException extends RuntimeException {

    public ToolInputException(String message) {
        super(message);
    }
}
