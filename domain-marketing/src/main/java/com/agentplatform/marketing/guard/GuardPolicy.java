package com.agentplatform.marketing.guard;

/**
 * 护栏策略：确定性校验层可配置的上限。
 *
 * @param maxReachCap  单次圈选允许的触达人数上限（预算/风险护栏）
 * @param maxConditions 条件总数上限（conditions + excludes）
 */
public record GuardPolicy(int maxReachCap, int maxConditions) {

    public static GuardPolicy defaults() {
        return new GuardPolicy(1_000_000, 20);
    }
}
