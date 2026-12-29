package com.agentplatform.app.segment;

import com.agentplatform.marketing.dsl.SegmentDsl;
import com.agentplatform.marketing.engine.SegmentEstimate;

import java.util.List;

/**
 * 一次圈选 Agent 执行的完整结果。
 *
 * @param success         是否最终生成了通过校验的 DSL 并完成试算
 * @param query           原始自然语言需求
 * @param modelName       使用的模型名
 * @param dsl             最终通过校验的 DSL；失败时为 null
 * @param failureReason   失败原因；成功时为 NONE
 * @param errorMessage    失败说明；成功时为 null
 * @param attempts        每次尝试的记录（含失败原因与错误码）
 * @param estimate        试算结果；失败时为 null
 * @param totalInputTokens 累计输入 token
 * @param totalOutputTokens 累计输出 token
 * @param totalLatencyMs  端到端耗时（毫秒）
 */
public record SegmentAgentResult(
        boolean success,
        String query,
        String modelName,
        SegmentDsl dsl,
        FailureReason failureReason,
        String errorMessage,
        List<SegmentAttempt> attempts,
        SegmentEstimate estimate,
        int totalInputTokens,
        int totalOutputTokens,
        long totalLatencyMs
) {
    public SegmentAgentResult {
        attempts = attempts == null ? List.of() : List.copyOf(attempts);
    }

    public int attemptCount() {
        return attempts.size();
    }
}
