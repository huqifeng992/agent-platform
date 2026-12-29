package com.agentplatform.app.segment;

/** Agent 执行失败的原因分类，后续评测框架按此统计失败分布。 */
public enum FailureReason {
    NONE,
    MODEL_ERROR,
    PARSE_ERROR,
    VALIDATION_FAILED
}
