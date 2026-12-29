package com.agentplatform.marketing.tag;

import java.util.List;

/**
 * 标签元数据定义（标签库中的一条目录记录）。
 *
 * @param name          标签名，如 user.gender
 * @param type          数据类型
 * @param description   业务口径说明，后续阶段会作为 RAG 知识库与工具返回给模型
 * @param allowedValues ENUM 的枚举值集合 / STRING_SET 的合法取值集合
 * @param min           数值标签最小值（可空）
 * @param max           数值标签最大值（可空）
 * @param queryable     是否允许用于营销圈选；false 表示敏感/受限标签
 */
public record TagDefinition(
        String name,
        TagType type,
        String description,
        List<String> allowedValues,
        Double min,
        Double max,
        boolean queryable
) {
    public TagDefinition {
        allowedValues = allowedValues == null ? List.of() : List.copyOf(allowedValues);
    }

    public static TagDefinition enumTag(String name, String description, List<String> allowedValues) {
        return new TagDefinition(name, TagType.ENUM, description, allowedValues, null, null, true);
    }

    public static TagDefinition numberTag(String name, String description, double min, double max) {
        return new TagDefinition(name, TagType.NUMBER, description, List.of(), min, max, true);
    }

    public static TagDefinition booleanTag(String name, String description, boolean queryable) {
        return new TagDefinition(name, TagType.BOOLEAN, description, List.of(), null, null, queryable);
    }

    public static TagDefinition stringSetTag(String name, String description, List<String> allowedValues) {
        return new TagDefinition(name, TagType.STRING_SET, description, allowedValues, null, null, true);
    }
}
