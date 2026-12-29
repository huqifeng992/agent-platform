package com.agentplatform.marketing.dsl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;

/** 人群圈选 DSL 的 JSON 解析与序列化入口。 */
public final class SegmentDslParser {

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, true);

    private SegmentDslParser() {
    }

    /**
     * 将 JSON 文本解析为 DSL 对象。结构不符合定义时抛出 {@link DslParseException}。
     * 注意：本方法只负责语法/结构解析，业务规则校验由 SegmentValidator 完成。
     */
    public static SegmentDsl parse(String json) {
        if (json == null || json.isBlank()) {
            throw new DslParseException("DSL JSON 不能为空", null);
        }
        try {
            return MAPPER.readValue(json, SegmentDsl.class);
        } catch (JsonProcessingException e) {
            throw new DslParseException("DSL JSON 解析失败: " + e.getOriginalMessage(), e);
        }
    }

    /** 将 DSL 对象序列化为紧凑 JSON，用于日志、diff 与评测比对。 */
    public static String toJson(SegmentDsl dsl) {
        try {
            return MAPPER.writeValueAsString(dsl);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("DSL 序列化失败", e);
        }
    }
}
