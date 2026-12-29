package com.agentplatform.server.web;

/** POST /api/segment/generate 请求体。 */
public record GenerateSegmentRequest(String query) {
}
