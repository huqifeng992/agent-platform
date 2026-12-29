package com.agentplatform.observe;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 工作流的一次节点执行记录，是后续 Trace 可视化与评测归因的最小单元。
 *
 * @param spanId      Span 序号标识，如 span-1
 * @param nodeId      节点 ID
 * @param nodeType    节点类型：LLM / TOOL / GUARD / APPROVAL / HUMAN
 * @param status      执行状态
 * @param startedAt   开始时间（epoch millis）
 * @param latencyMs   耗时（毫秒）
 * @param attributes  节点自定义属性（模型、token、工具名、业务指标等）
 * @param error       失败信息；成功时为 null
 */
public record TraceSpan(
        String spanId,
        String nodeId,
        String nodeType,
        SpanStatus status,
        long startedAt,
        long latencyMs,
        Map<String, Object> attributes,
        String error
) {
    public TraceSpan {
        attributes = attributes == null ? Map.of() : java.util.Collections.unmodifiableMap(new LinkedHashMap<>(attributes));
    }
}
