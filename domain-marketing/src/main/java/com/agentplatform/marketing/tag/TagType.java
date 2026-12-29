package com.agentplatform.marketing.tag;

/** 标签数据类型，决定可用的操作符与取值校验规则。 */
public enum TagType {
    /** 枚举：取值必须在 allowedValues 内，支持 EQ/NEQ/IN/NOT_IN。 */
    ENUM,
    /** 数值：支持 EQ/NEQ/GT/GTE/LT/LTE/BETWEEN，可配置最小值/最大值。 */
    NUMBER,
    /** 布尔：支持 EQ/NEQ。 */
    BOOLEAN,
    /** 字符串集合（如近30天浏览品类）：支持 CONTAINS/NOT_CONTAINS，取值须在 allowedValues 内。 */
    STRING_SET
}
