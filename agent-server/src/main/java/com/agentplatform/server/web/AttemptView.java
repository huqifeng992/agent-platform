package com.agentplatform.server.web;

import com.agentplatform.marketing.guard.ValidationError;

import java.util.List;

/** 单次尝试的 API 视图。 */
public record AttemptView(
        int attempt,
        boolean valid,
        String parseError,
        List<ValidationError> validationErrors,
        int inputTokens,
        int outputTokens,
        long latencyMs,
        String rawOutput,
        String extractedJson
) {
}
