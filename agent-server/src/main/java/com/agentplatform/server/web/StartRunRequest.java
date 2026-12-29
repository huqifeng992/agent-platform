package com.agentplatform.server.web;

/** POST /api/workflows/segment-plan/runs 请求体。 */
public record StartRunRequest(String query) {
}
