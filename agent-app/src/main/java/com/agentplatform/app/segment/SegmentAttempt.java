package com.agentplatform.app.segment;

import com.agentplatform.marketing.guard.ValidationError;

import java.util.List;

/**
 * 单次尝试的完整记录（可观测与评测的最小单元）。
 *
 * @param attempt          尝试序号，从 1 开始
 * @param rawOutput        模型原始输出
 * @param extractedJson    从原始输出中提取出的 JSON 文本
 * @param parseError       JSON 解析错误；解析成功时为 null
 * @param validationErrors 校验错误列表；解析失败时为空
 * @param valid            本次尝试是否通过校验
 * @param inputTokens      本次模型调用输入 token 数
 * @param outputTokens     本次模型调用输出 token 数
 * @param latencyMs        本次模型调用耗时（毫秒）
 */
public record SegmentAttempt(
        int attempt,
        String rawOutput,
        String extractedJson,
        String parseError,
        List<ValidationError> validationErrors,
        boolean valid,
        int inputTokens,
        int outputTokens,
        long latencyMs
) {
    public SegmentAttempt {
        validationErrors = validationErrors == null ? List.of() : List.copyOf(validationErrors);
    }
}
