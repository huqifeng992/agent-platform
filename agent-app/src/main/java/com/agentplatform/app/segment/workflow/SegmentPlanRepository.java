package com.agentplatform.app.segment.workflow;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/** 进程内圈选方案存储（P2 用于承接 HITL 审批通过后的 WRITE 工具落库）。 */
public final class SegmentPlanRepository {

    private final Map<String, SegmentPlan> plans = new ConcurrentHashMap<>();
    private final List<String> order = new CopyOnWriteArrayList<>();
    private final AtomicInteger sequence = new AtomicInteger();

    public SegmentPlan save(String runId, String query, String dslJson, int matchedCount,
                            int reachCount, double estimatedCost, String submittedBy) {
        String planId = String.format("PLAN-%04d", sequence.incrementAndGet());
        SegmentPlan plan = new SegmentPlan(planId, runId, query, dslJson, matchedCount, reachCount,
                estimatedCost, submittedBy, "SUBMITTED", System.currentTimeMillis());
        plans.put(planId, plan);
        order.add(planId);
        return plan;
    }

    public Optional<SegmentPlan> find(String planId) {
        return planId == null ? Optional.empty() : Optional.ofNullable(plans.get(planId));
    }

    /** 最新提交的在前。 */
    public List<SegmentPlan> findAll() {
        List<SegmentPlan> result = new ArrayList<>(order.size());
        for (int i = order.size() - 1; i >= 0; i--) {
            SegmentPlan plan = plans.get(order.get(i));
            if (plan != null) {
                result.add(plan);
            }
        }
        return result;
    }
}
