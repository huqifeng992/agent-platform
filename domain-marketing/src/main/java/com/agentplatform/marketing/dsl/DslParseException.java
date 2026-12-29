package com.agentplatform.marketing.dsl;

/** DSL 无法被解析为合法 JSON 结构时抛出（语法错误、未知字段、非法枚举值等）。 */
public class DslParseException extends RuntimeException {

    public DslParseException(String message, Throwable cause) {
        super(message, cause);
    }
}
