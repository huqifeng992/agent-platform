package com.agentplatform.server.web;

/** 审批请求体（actor、comment 均可选）。 */
public record ApprovalRequest(String actor, String comment) {
}
