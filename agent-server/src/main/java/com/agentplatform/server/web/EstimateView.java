package com.agentplatform.server.web;

import com.agentplatform.marketing.engine.SegmentEstimate;

import java.util.List;

/** 试算结果的 API 视图。 */
public record EstimateView(
        int totalUsers,
        int matchedCount,
        int reachCount,
        boolean capped,
        double matchedRate,
        List<UserView> sample
) {
    public static EstimateView from(SegmentEstimate estimate) {
        return new EstimateView(
                estimate.totalUsers(),
                estimate.matchedCount(),
                estimate.reachCount(),
                estimate.capped(),
                estimate.matchedRate(),
                estimate.sample().stream().map(UserView::from).toList());
    }
}
