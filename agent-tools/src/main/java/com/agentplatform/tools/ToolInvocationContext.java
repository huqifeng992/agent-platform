package com.agentplatform.tools;

/**
 * 工具调用上下文：用于审计与追踪。
 *
 * @param runId 所属工作流运行 ID（非工作流调用可为 null）
 * @param actor 调用主体，如 system:agent、human:web
 */
public record ToolInvocationContext(String runId, String actor) {
}
