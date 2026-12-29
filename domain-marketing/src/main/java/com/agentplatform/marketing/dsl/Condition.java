package com.agentplatform.marketing.dsl;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * 单条圈选条件，例如 {"tag":"user.gender","op":"EQ","value":"F"}。
 * value 保留原始 JSON 节点，由校验器按标签类型做严格校验。
 */
public record Condition(String tag, Operator op, JsonNode value) {
}
