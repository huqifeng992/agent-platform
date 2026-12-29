package com.agentplatform.marketing.dsl;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.util.List;

/**
 * 人群圈选 DSL 的根对象（版本 1.0）。
 *
 * <p>语义：
 * <ul>
 *   <li>conditions 非空，按 logic（AND/OR）组合，全部满足才进入候选集；</li>
 *   <li>excludes 可空，列表中任意一条命中即被排除（OR 语义）；</li>
 *   <li>maxReach 可空，用于限制最终触达人数上限（预算护栏）。</li>
 * </ul>
 */
@JsonPropertyOrder({"version", "logic", "conditions", "excludes", "maxReach"})
public record SegmentDsl(
        String version,
        LogicOp logic,
        List<Condition> conditions,
        List<Condition> excludes,
        Integer maxReach
) {
}
