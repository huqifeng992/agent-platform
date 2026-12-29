package com.agentplatform.core.model;

/**
 * 一次模型调用的结果。
 *
 * @param content        模型输出文本
 * @param inputTokens    输入 token 数（不可用时为 0）
 * @param outputTokens   输出 token 数（不可用时为 0）
 * @param modelName      实际模型名
 * @param latencyMs      调用耗时（毫秒）
 */
public record ModelResponse(String content, int inputTokens, int outputTokens, String modelName, long latencyMs) {
}
