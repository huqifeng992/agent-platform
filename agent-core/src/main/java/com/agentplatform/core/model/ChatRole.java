package com.agentplatform.core.model;

/** 平台内统一的对话角色，避免业务代码直接依赖具体 LLM SDK 的消息类型。 */
public enum ChatRole {
    SYSTEM,
    USER,
    ASSISTANT
}
