package com.agentplatform.core.model;

/** 模型调用失败（网络、鉴权、限流、超时等）时抛出。 */
public class ModelCallException extends RuntimeException {

    public ModelCallException(String message, Throwable cause) {
        super(message, cause);
    }
}
