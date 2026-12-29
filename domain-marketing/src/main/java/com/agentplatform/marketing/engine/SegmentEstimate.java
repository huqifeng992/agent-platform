package com.agentplatform.marketing.engine;

import com.agentplatform.marketing.data.SyntheticUser;

import java.util.List;

/**
 * 圈选试算结果。
 *
 * @param totalUsers   参与试算的用户总数
 * @param matchedCount 满足条件的用户数
 * @param reachCount   实际可触达人数（受 maxReach 上限约束）
 * @param capped       matchedCount 是否超过 maxReach 被截断
 * @param sample       命中的用户样本（最多 sampleSize 条）
 */
public record SegmentEstimate(
        int totalUsers,
        int matchedCount,
        int reachCount,
        boolean capped,
        List<SyntheticUser> sample
) {
    public SegmentEstimate {
        sample = sample == null ? List.of() : List.copyOf(sample);
    }

    public double matchedRate() {
        return totalUsers == 0 ? 0.0 : (double) matchedCount / totalUsers;
    }
}
