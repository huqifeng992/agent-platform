package com.agentplatform.tools;

/**
 * 工具调用审计记录。
 */
public record ToolAuditEntry(
        long seq,
        String toolName,
        ToolAccess access,
        String runId,
        String actor,
        boolean success,
        long latencyMs,
        long timestamp,
        String error
) {
}
