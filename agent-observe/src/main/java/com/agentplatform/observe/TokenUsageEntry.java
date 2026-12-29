package com.agentplatform.observe;

/**
 * 一次模型调用的 Token 消耗记录。
 *
 * @param runId        所属工作流运行 ID（非工作流调用可为空）
 * @param nodeId       所属节点 ID
 * @param model        模型名
 * @param inputTokens  输入 token 数
 * @param outputTokens 输出 token 数
 * @param timestamp    记录时间（epoch millis）
 */
public record TokenUsageEntry(
        String runId,
        String nodeId,
        String model,
        int inputTokens,
        int outputTokens,
        long timestamp
) {
}
