package com.agentplatform.app.segment.workflow;

/**
 * 方案提交的合规护栏策略。
 *
 * @param unitCostYuan  预估单人权益成本（元/人）
 * @param budgetCapYuan 单次方案预算上限（元）
 */
public record PlanPolicy(double unitCostYuan, double budgetCapYuan) {

    public PlanPolicy {
        if (unitCostYuan < 0) {
            throw new IllegalArgumentException("unitCostYuan 不能为负数");
        }
        if (budgetCapYuan < 0) {
            throw new IllegalArgumentException("budgetCapYuan 不能为负数");
        }
    }

    public static PlanPolicy defaults() {
        return new PlanPolicy(0.5, 50_000.0);
    }
}
