package com.agentplatform.server.web;

import com.agentplatform.app.segment.SegmentAgentResult;
import com.agentplatform.app.segment.SegmentAttempt;
import com.agentplatform.marketing.dsl.SegmentDsl;

import java.util.List;

/** POST /api/segment/generate 响应体。 */
public record GenerateSegmentResponse(
        boolean success,
        String query,
        String modelName,
        String failureReason,
        String errorMessage,
        SegmentDsl dsl,
        List<AttemptView> attempts,
        EstimateView estimate,
        int totalInputTokens,
        int totalOutputTokens,
        long totalLatencyMs
) {
    public static GenerateSegmentResponse from(SegmentAgentResult result) {
        List<AttemptView> attempts = result.attempts().stream().map(GenerateSegmentResponse::toView).toList();
        return new GenerateSegmentResponse(
                result.success(),
                result.query(),
                result.modelName(),
                result.failureReason().name(),
                result.errorMessage(),
                result.dsl(),
                attempts,
                result.estimate() == null ? null : EstimateView.from(result.estimate()),
                result.totalInputTokens(),
                result.totalOutputTokens(),
                result.totalLatencyMs());
    }

    private static AttemptView toView(SegmentAttempt attempt) {
        return new AttemptView(
                attempt.attempt(),
                attempt.valid(),
                attempt.parseError(),
                attempt.validationErrors(),
                attempt.inputTokens(),
                attempt.outputTokens(),
                attempt.latencyMs(),
                attempt.rawOutput(),
                attempt.extractedJson());
    }
}
