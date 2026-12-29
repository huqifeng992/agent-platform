package com.agentplatform.app.segment.workflow;

/**
 * 已提交的营销圈选方案（模拟写入产物，存于内存）。
 */
public record SegmentPlan(
        String planId,
        String runId,
        String query,
        String dslJson,
        int matchedCount,
        int reachCount,
        double estimatedCost,
        String submittedBy,
        String status,
        long createdAt
) {
}
