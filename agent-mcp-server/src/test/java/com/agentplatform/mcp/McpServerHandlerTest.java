package com.agentplatform.mcp;

import com.agentplatform.marketing.data.SyntheticDataGenerator;
import com.agentplatform.marketing.engine.SegmentEngine;
import com.agentplatform.marketing.guard.SegmentValidator;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class McpServerHandlerTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final String VALID_DSL_JSON = """
            {"version":"1.0","logic":"AND","conditions":[
              {"tag":"user.gender","op":"EQ","value":"F"},
              {"tag":"user.city","op":"IN","value":["上海"]},
              {"tag":"behavior.browse_category_30d","op":"CONTAINS","value":"母婴"}
            ],"maxReach":100000}
            """;

    private static final String INVALID_DSL_JSON = VALID_DSL_JSON.replace("\"value\":\"F\"", "\"value\":\"女\"");

    private McpServerHandler handler;

    @BeforeEach
    void setUp() {
        SegmentValidator validator = new SegmentValidator();
        handler = new McpServerHandler(validator, new SegmentEngine(validator),
                new SyntheticDataGenerator().generate(2_000, 42L));
    }

    private JsonNode request(String line) throws Exception {
        Optional<String> response = handler.handle(line);
        assertThat(response).isPresent();
        return MAPPER.readTree(response.get());
    }

    private JsonNode toolCall(int id, String name, String argumentsJson) throws Exception {
        return request("{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"method\":\"tools/call\",\"params\":{\"name\":\""
                + name + "\",\"arguments\":" + argumentsJson + "}}");
    }

    private static JsonNode toolPayload(JsonNode response) throws Exception {
        JsonNode result = response.get("result");
        assertThat(result.path("isError").asBoolean()).isFalse();
        assertThat(result.path("content").get(0).path("type").asText()).isEqualTo("text");
        return MAPPER.readTree(result.path("content").get(0).path("text").asText());
    }

    @Test
    void initializeNegotiatesProtocolAndReportsCapabilities() throws Exception {
        JsonNode response = request("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":"
                + "{\"protocolVersion\":\"2025-06-18\",\"capabilities\":{},\"clientInfo\":{\"name\":\"test\",\"version\":\"1.0\"}}}");

        assertThat(response.path("jsonrpc").asText()).isEqualTo("2.0");
        assertThat(response.path("id").asInt()).isEqualTo(1);
        JsonNode result = response.path("result");
        assertThat(result.path("protocolVersion").asText()).isEqualTo("2025-06-18");
        assertThat(result.path("capabilities").path("tools").isObject()).isTrue();
        assertThat(result.path("serverInfo").path("name").asText()).isEqualTo("agent-platform-marketing");
        assertThat(result.path("instructions").asText()).contains("estimate_segment");
    }

    @Test
    void initializeWithoutVersionFallsBackToDefault() throws Exception {
        JsonNode response = request("{\"jsonrpc\":\"2.0\",\"id\":\"init-1\",\"method\":\"initialize\",\"params\":{}}");

        assertThat(response.path("id").asText()).isEqualTo("init-1");
        assertThat(response.path("result").path("protocolVersion").asText())
                .isEqualTo(McpServerHandler.DEFAULT_PROTOCOL_VERSION);
    }

    @Test
    void notificationsProduceNoResponse() {
        assertThat(handler.handle("{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}")).isEmpty();
        assertThat(handler.handle("{\"jsonrpc\":\"2.0\",\"method\":\"notifications/cancelled\",\"params\":{}}")).isEmpty();
    }

    @Test
    void pingReturnsEmptyResult() throws Exception {
        JsonNode response = request("{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"ping\"}");

        assertThat(response.path("id").asInt()).isEqualTo(2);
        assertThat(response.path("result").isObject()).isTrue();
        assertThat(response.path("result").size()).isZero();
    }

    @Test
    void toolsListExposesThreeReadOnlyToolsWithSchemas() throws Exception {
        JsonNode response = request("{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"tools/list\"}");

        JsonNode tools = response.path("result").path("tools");
        List<String> names = new ArrayList<>();
        tools.forEach(tool -> names.add(tool.path("name").asText()));
        assertThat(names).containsExactly("list_tags", "validate_segment", "estimate_segment");
        for (JsonNode tool : tools) {
            assertThat(tool.path("description").asText()).isNotBlank();
            assertThat(tool.path("inputSchema").path("type").asText()).isEqualTo("object");
        }
        JsonNode estimateTool = tools.get(2);
        assertThat(estimateTool.path("inputSchema").path("required").toString()).isEqualTo("[\"dsl\"]");
    }

    @Test
    void listTagsToolReturnsCatalogJson() throws Exception {
        JsonNode payload = toolPayload(toolCall(4, "list_tags", "{}"));

        assertThat(payload.isArray()).isTrue();
        assertThat(payload).hasSize(14);
        assertThat(payload.get(0).path("name").asText()).isEqualTo("user.gender");
        assertThat(payload.get(0).path("allowedValues").toString()).contains("F", "M", "UNKNOWN");
        assertThat(payload.get(13).path("name").asText()).isEqualTo("risk.blacklist");
        assertThat(payload.get(13).path("queryable").asBoolean()).isFalse();
    }

    @Test
    void validateSegmentToolReportsValidAndInvalidDsl() throws Exception {
        JsonNode validPayload = toolPayload(toolCall(5, "validate_segment",
                "{\"dsl\":" + VALID_DSL_JSON + "}"));
        assertThat(validPayload.path("valid").asBoolean()).isTrue();
        assertThat(validPayload.path("errors")).isEmpty();

        JsonNode invalidPayload = toolPayload(toolCall(6, "validate_segment",
                "{\"dsl\":" + INVALID_DSL_JSON + "}"));
        assertThat(invalidPayload.path("valid").asBoolean()).isFalse();
        assertThat(invalidPayload.path("errors").get(0).path("code").asText()).isEqualTo("VALUE_NOT_ALLOWED");
        assertThat(invalidPayload.path("errors").get(0).path("path").asText()).isEqualTo("conditions[0].value");
    }

    @Test
    void validateSegmentHandlesMalformedDslGracefully() throws Exception {
        JsonNode payload = toolPayload(toolCall(7, "validate_segment", "{\"dsl\":\"not-json\"}"));

        assertThat(payload.path("valid").asBoolean()).isFalse();
        assertThat(payload.path("parseError").asText()).isNotBlank();
    }

    @Test
    void estimateSegmentToolReturnsCounts() throws Exception {
        JsonNode payload = toolPayload(toolCall(8, "estimate_segment",
                "{\"dsl\":" + VALID_DSL_JSON + "}"));

        assertThat(payload.path("valid").asBoolean()).isTrue();
        assertThat(payload.path("totalUsers").asInt()).isEqualTo(2_000);
        int matched = payload.path("matchedCount").asInt();
        assertThat(matched).isPositive();
        assertThat(payload.path("reachCount").asInt()).isEqualTo(matched);
        assertThat(payload.path("capped").asBoolean()).isFalse();
        assertThat(payload.path("matchedRate").asDouble()).isGreaterThan(0.0);
    }

    @Test
    void estimateSegmentToolDoesNotEstimateInvalidDsl() throws Exception {
        JsonNode payload = toolPayload(toolCall(9, "estimate_segment",
                "{\"dsl\":" + INVALID_DSL_JSON + "}"));

        assertThat(payload.path("valid").asBoolean()).isFalse();
        assertThat(payload.path("errors").get(0).path("code").asText()).isEqualTo("VALUE_NOT_ALLOWED");
        assertThat(payload.has("matchedCount")).isFalse();
    }

    @Test
    void unknownToolReturnsInvalidParamsError() throws Exception {
        JsonNode response = toolCall(10, "submit_segment_plan", "{}");

        assertThat(response.has("error")).isTrue();
        assertThat(response.path("error").path("code").asInt()).isEqualTo(-32602);
        assertThat(response.path("error").path("message").asText()).contains("Unknown tool");
    }

    @Test
    void missingRequiredArgumentReturnsInvalidParamsError() throws Exception {
        JsonNode response = toolCall(11, "validate_segment", "{}");

        assertThat(response.path("error").path("code").asInt()).isEqualTo(-32602);
        assertThat(response.path("error").path("message").asText()).contains("dsl");
    }

    @Test
    void unknownMethodReturnsMethodNotFound() throws Exception {
        JsonNode response = request("{\"jsonrpc\":\"2.0\",\"id\":12,\"method\":\"resources/list\"}");

        assertThat(response.path("error").path("code").asInt()).isEqualTo(-32601);
    }

    @Test
    void parseErrorReturns32700WithNullId() throws Exception {
        JsonNode response = request("{oops");

        assertThat(response.has("id")).isTrue();
        assertThat(response.get("id").isNull()).isTrue();
        assertThat(response.path("error").path("code").asInt()).isEqualTo(-32700);
    }

    @Test
    void invalidRequestWithoutMethodReturns32600() throws Exception {
        JsonNode response = request("{\"jsonrpc\":\"2.0\",\"id\":13}");

        assertThat(response.path("error").path("code").asInt()).isEqualTo(-32600);
    }
}
