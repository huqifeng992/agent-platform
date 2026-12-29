package com.agentplatform.marketing.guard;

/** 圈选 DSL 校验错误码。评测框架会按错误码统计 Agent 的失败类型分布。 */
public enum ValidationErrorCode {
    INVALID_DSL,
    INVALID_VERSION,
    INVALID_LOGIC,
    EMPTY_CONDITIONS,
    TOO_MANY_CONDITIONS,
    INVALID_CONDITION,
    UNKNOWN_TAG,
    TAG_NOT_QUERYABLE,
    DUPLICATE_TAG,
    INVALID_OPERATOR,
    INVALID_VALUE,
    VALUE_NOT_ALLOWED,
    NUMBER_OUT_OF_RANGE,
    INVALID_MAX_REACH,
    MAX_REACH_EXCEEDED
}
