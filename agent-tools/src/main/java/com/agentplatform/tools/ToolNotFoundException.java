package com.agentplatform.tools;

/** 调用了未注册的工具。 */
public class ToolNotFoundException extends RuntimeException {

    public ToolNotFoundException(String message) {
        super(message);
    }
}
