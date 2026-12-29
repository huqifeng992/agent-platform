package com.agentplatform.mcp;

import com.agentplatform.marketing.data.SyntheticDataGenerator;
import com.agentplatform.marketing.data.SyntheticUser;
import com.agentplatform.marketing.dsl.DslParseException;
import com.agentplatform.marketing.dsl.SegmentDsl;
import com.agentplatform.marketing.dsl.SegmentDslParser;
import com.agentplatform.marketing.engine.SegmentEngine;
import com.agentplatform.marketing.engine.SegmentEstimate;
import com.agentplatform.marketing.guard.SegmentValidator;
import com.agentplatform.marketing.guard.ValidationResult;
import com.agentplatform.marketing.tag.TagCatalog;
import com.agentplatform.marketing.tag.TagDefinition;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * 极简 MCP（Model Context Protocol）服务端协议处理器：JSON-RPC 2.0 over stdio。
 *
 * <p>实现 MCP 基础能力：initialize / ping / tools/list / tools/call；
 * 暴露营销领域只读与试算工具：list_tags、validate_segment、estimate_segment。
 * 不暴露 WRITE 工具——写入类操作必须经过平台工作流的人工审批节点。
 *
 * <p>只处理协议语义，不关心传输；{@link McpServerMain} 负责按行读写 stdio。
 */
public final class McpServerHandler {

    public static final String SERVER_NAME = "agent-platform-marketing";
    public static final String SERVER_VERSION = "0.3.0";
    public static final String DEFAULT_PROTOCOL_VERSION = "2025-06-18";

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Set<String> KNOWN_TOOLS = Set.of("list_tags", "validate_segment", "estimate_segment");

    private final SegmentValidator validator;
    private final SegmentEngine engine;
    private final List<SyntheticUser> dataset;
    private final ArrayNode toolDefinitions;

    public McpServerHandler(SegmentValidator validator, SegmentEngine engine, List<SyntheticUser> dataset) {
        this.validator = Objects.requireNonNull(validator, "validator");
        this.engine = Objects.requireNonNull(engine, "engine");
        this.dataset = List.copyOf(Objects.requireNonNull(dataset, "dataset"));
        this.toolDefinitions = buildToolDefinitions();
    }

    /** 构建默认处理器：生成 50000 个合成用户（seed=42）。 */
    public static McpServerHandler createDefault() {
        SegmentValidator validator = new SegmentValidator();
        return new McpServerHandler(validator, new SegmentEngine(validator),
                new SyntheticDataGenerator().generate(50_000, 42L));
    }

    /**
     * 处理一行 JSON-RPC 消息，返回需要写回的一行响应；通知类消息返回 empty。
     */
    public Optional<String> handle(String line) {
        JsonNode root;
        try {
            root = MAPPER.readTree(line);
        } catch (JsonProcessingException e) {
            return Optional.of(write(errorResponse(null, -32700, "Parse error")));
        }
        if (root == null || !root.isObject()) {
            return Optional.of(write(errorResponse(null, -32600, "Invalid Request")));
        }
        JsonNode id = root.get("id");
        boolean hasId = id != null && !id.isNull();
        String method = root.path("method").asText(null);
        if (method == null) {
            return hasId ? Optional.of(write(errorResponse(id, -32600, "Invalid Request"))) : Optional.empty();
        }
        JsonNode params = root.path("params");

        // 通知（无 id）不需要响应
        if (!hasId) {
            return Optional.empty();
        }
        try {
            return Optional.of(write(switch (method) {
                case "initialize" -> successResponse(id, initializeResult(params));
                case "ping" -> successResponse(id, MAPPER.createObjectNode());
                case "tools/list" -> successResponse(id, toolsListResult());
                case "tools/call" -> toolsCall(id, params);
                default -> errorResponse(id, -32601, "Method not found: " + method);
            }));
        } catch (RuntimeException e) {
            return Optional.of(write(errorResponse(id, -32603, "Internal error: " + e.getMessage())));
        }
    }

    private ObjectNode initializeResult(JsonNode params) {
        String requested = params.path("protocolVersion").asText("");
        String protocolVersion = requested.isBlank() ? DEFAULT_PROTOCOL_VERSION : requested;
        ObjectNode result = MAPPER.createObjectNode();
        result.put("protocolVersion", protocolVersion);
        ObjectNode capabilities = result.putObject("capabilities");
        ObjectNode tools = capabilities.putObject("tools");
        tools.put("listChanged", false);
        ObjectNode serverInfo = result.putObject("serverInfo");
        serverInfo.put("name", SERVER_NAME);
        serverInfo.put("version", SERVER_VERSION);
        result.put("instructions", "营销人群圈选领域工具（只读与试算）：list_tags、validate_segment、estimate_segment。"
                + "写入类操作请通过 agent-platform 工作流的审批流程执行。");
        return result;
    }

    private ObjectNode toolsListResult() {
        ObjectNode result = MAPPER.createObjectNode();
        result.set("tools", toolDefinitions.deepCopy());
        return result;
    }

    private ObjectNode toolsCall(JsonNode id, JsonNode params) {
        String name = params.path("name").asText(null);
        JsonNode arguments = params.path("arguments");
        ObjectNode args = arguments.isObject() ? (ObjectNode) arguments : MAPPER.createObjectNode();
        if (name == null || !KNOWN_TOOLS.contains(name)) {
            return errorResponse(id, -32602, "Unknown tool: " + name);
        }
        if (!name.equals("list_tags") && args.path("dsl").isMissingNode()) {
            return errorResponse(id, -32602, "Invalid params: 缺少必填参数 dsl");
        }
        System.err.printf("[mcp] tools/call %s%n", name);
        return successResponse(id, dispatchTool(name, args));
    }

    private ObjectNode dispatchTool(String name, ObjectNode args) {
        return switch (name) {
            case "list_tags" -> toolResult(listTags(), false);
            case "validate_segment" -> toolResult(validateSegment(args.get("dsl")), false);
            case "estimate_segment" -> toolResult(estimateSegment(args.get("dsl")), false);
            default -> throw new IllegalStateException("unexpected tool: " + name);
        };
    }

    private String listTags() {
        List<Map<String, Object>> tags = new ArrayList<>();
        for (TagDefinition tag : TagCatalog.all()) {
            Map<String, Object> view = new java.util.LinkedHashMap<>();
            view.put("name", tag.name());
            view.put("type", tag.type().name());
            view.put("description", tag.description());
            view.put("allowedValues", tag.allowedValues());
            view.put("min", tag.min());
            view.put("max", tag.max());
            view.put("queryable", tag.queryable());
            tags.add(view);
        }
        return toJson(tags);
    }

    private String validateSegment(JsonNode dslNode) {
        SegmentDsl dsl;
        try {
            dsl = parseDsl(dslNode);
        } catch (DslParseException e) {
            return toJson(Map.of("valid", false, "parseError", e.getMessage(), "errors", List.of()));
        }
        ValidationResult result = validator.validate(dsl);
        Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("valid", result.valid());
        out.put("errors", result.errors().stream().map(err -> {
            Map<String, Object> item = new java.util.LinkedHashMap<>();
            item.put("code", err.code().name());
            item.put("path", err.path());
            item.put("message", err.message());
            return item;
        }).toList());
        return toJson(out);
    }

    private String estimateSegment(JsonNode dslNode) {
        SegmentDsl dsl;
        try {
            dsl = parseDsl(dslNode);
        } catch (DslParseException e) {
            return toJson(Map.of("valid", false, "parseError", e.getMessage(), "errors", List.of()));
        }
        ValidationResult validation = validator.validate(dsl);
        if (!validation.valid()) {
            Map<String, Object> out = new java.util.LinkedHashMap<>();
            out.put("valid", false);
            out.put("errors", validation.errors().stream().map(err -> {
                Map<String, Object> item = new java.util.LinkedHashMap<>();
                item.put("code", err.code().name());
                item.put("path", err.path());
                item.put("message", err.message());
                return item;
            }).toList());
            return toJson(out);
        }
        SegmentEstimate estimate = engine.estimate(dsl, dataset, 0);
        Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("valid", true);
        out.put("totalUsers", estimate.totalUsers());
        out.put("matchedCount", estimate.matchedCount());
        out.put("reachCount", estimate.reachCount());
        out.put("capped", estimate.capped());
        out.put("matchedRate", estimate.matchedRate());
        return toJson(out);
    }

    private static SegmentDsl parseDsl(JsonNode dslNode) {
        if (dslNode == null || dslNode.isNull()) {
            throw new DslParseException("dsl 不能为空", null);
        }
        String json = dslNode.isTextual() ? dslNode.asText() : dslNode.toString();
        return SegmentDslParser.parse(json);
    }

    private ObjectNode toolResult(String text, boolean isError) {
        ObjectNode result = MAPPER.createObjectNode();
        ArrayNode content = result.putArray("content");
        ObjectNode item = content.addObject();
        item.put("type", "text");
        item.put("text", text);
        result.put("isError", isError);
        return result;
    }

    private ArrayNode buildToolDefinitions() {
        ArrayNode tools = MAPPER.createArrayNode();
        tools.add(toolDefinition("list_tags",
                "列出全部营销标签元数据（名称、类型、口径、允许取值/范围、是否可圈选）", Map.of()));

        Map<String, Object> dslProperties = Map.of("dsl",
                Map.of("type", "object", "description", "符合人群圈选 DSL v1.0 的 JSON 对象"));
        tools.add(toolDefinition("validate_segment",
                "对圈选 DSL 做确定性校验，返回是否合法以及全部错误码（只读，不执行圈选）",
                dslProperties));
        tools.add(toolDefinition("estimate_segment",
                "校验并试算圈选 DSL，返回总用户数、命中人数、可触达人数（受 maxReach 截断）、是否截断与命中率（无副作用）",
                dslProperties));
        return tools;
    }

    private ObjectNode toolDefinition(String name, String description, Map<String, Object> properties) {
        ObjectNode tool = MAPPER.createObjectNode();
        tool.put("name", name);
        tool.put("description", description);
        ObjectNode schema = tool.putObject("inputSchema");
        schema.put("type", "object");
        schema.set("properties", MAPPER.valueToTree(properties));
        ArrayNode required = schema.putArray("required");
        if (!properties.isEmpty()) {
            properties.keySet().forEach(required::add);
        }
        return tool;
    }

    private ObjectNode successResponse(JsonNode id, ObjectNode result) {
        ObjectNode response = MAPPER.createObjectNode();
        response.put("jsonrpc", "2.0");
        response.set("id", id);
        response.set("result", result);
        return response;
    }

    private ObjectNode errorResponse(JsonNode id, int code, String message) {
        ObjectNode response = MAPPER.createObjectNode();
        response.put("jsonrpc", "2.0");
        if (id == null || id.isNull()) {
            response.putNull("id");
        } else {
            response.set("id", id);
        }
        ObjectNode error = response.putObject("error");
        error.put("code", code);
        error.put("message", message);
        return response;
    }

    private static String toJson(Object value) {
        try {
            return MAPPER.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("JSON 序列化失败", e);
        }
    }

    private static String write(JsonNode node) {
        try {
            return MAPPER.writeValueAsString(node);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("JSON 序列化失败", e);
        }
    }
}
