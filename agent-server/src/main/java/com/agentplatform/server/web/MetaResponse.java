package com.agentplatform.server.web;

/** GET /api/meta 响应体：前端展示与调试用的运行信息。 */
public record MetaResponse(
        String modelName,
        String provider,
        int datasetSize,
        int maxAttempts
) {
}
