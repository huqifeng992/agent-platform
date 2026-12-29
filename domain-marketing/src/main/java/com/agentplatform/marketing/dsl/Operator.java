package com.agentplatform.marketing.dsl;

/** 圈选条件支持的比较操作符，与标签类型的兼容矩阵由校验器约束。 */
public enum Operator {
    EQ,
    NEQ,
    IN,
    NOT_IN,
    GT,
    GTE,
    LT,
    LTE,
    BETWEEN,
    CONTAINS,
    NOT_CONTAINS
}
