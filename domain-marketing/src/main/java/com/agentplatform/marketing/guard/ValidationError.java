package com.agentplatform.marketing.guard;

/**
 * 单条校验错误。
 *
 * @param code    错误码
 * @param path    DSL 中的位置，如 conditions[0].value
 * @param message 人类可读的说明
 */
public record ValidationError(ValidationErrorCode code, String path, String message) {
}
