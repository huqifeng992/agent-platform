package com.agentplatform.app.segment.workflow;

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
import com.agentplatform.tools.ToolAccess;
import com.agentplatform.tools.ToolDefinition;
import com.agentplatform.tools.ToolRegistry;
import com.agentplatform.tools.ToolResult;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 营销域工具集：把确定性内核能力注册进 {@link ToolRegistry}，供工作流节点、Agent 与 MCP 复用。
 *
 * <p>工具分级：
 * <ul>
 *   <li>READ：list_tags、get_tag_detail、validate_segment</li>
 *   <li>DRY_RUN：estimate_segment（试算，无副作用）</li>
 *   <li>WRITE（requiresApproval）：submit_segment_plan（仅在工作流人工审批通过后执行）</li>
 * </ul>
 */
public final class MarketingTools {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private MarketingTools() {
    }

    public static void register(ToolRegistry registry, SegmentValidator validator, SegmentEngine engine,
                                List<SyntheticUser> dataset, int sampleSize,
                                SegmentPlanRepository planRepository) {
        registerListTags(registry);
        registerGetTagDetail(registry);
        registerValidateSegment(registry, validator);
        registerEstimateSegment(registry, validator, engine, dataset, sampleSize);
        registerSubmitSegmentPlan(registry, validator, planRepository);
    }

    private static void registerListTags(ToolRegistry registry) {
        ToolDefinition def = new ToolDefinition("list_tags",
                "列出全部标签元数据（名称、类型、口径、允许取值/范围、是否可圈选）",
                ToolAccess.READ, false,
                Map.of("type", "object", "properties", Map.of()));
        registry.register(def, input -> {
            List<Map<String, Object>> tags = new ArrayList<>();
            for (TagDefinition tag : TagCatalog.all()) {
                tags.add(tagView(tag));
            }
            return ToolResult.ok("共 " + tags.size() + " 个标签", Map.of("tags", tags));
        });
    }

    private static void registerGetTagDetail(ToolRegistry registry) {
        ToolDefinition def = new ToolDefinition("get_tag_detail",
                "查询单个标签的元数据与业务口径",
                ToolAccess.READ, false,
                Map.of("type", "object",
                        "properties", Map.of("tag", Map.of("type", "string", "description", "标签名，如 user.gender")),
                        "required", List.of("tag")));
        registry.register(def, input -> {
            String tagName = String.valueOf(input.get("tag"));
            TagDefinition tag = TagCatalog.find(tagName).orElse(null);
            if (tag == null) {
                return ToolResult.error("标签不存在: " + tagName);
            }
            return ToolResult.ok(tag.description(), tagView(tag));
        });
    }

    private static void registerValidateSegment(ToolRegistry registry, SegmentValidator validator) {
        ToolDefinition def = new ToolDefinition("validate_segment",
                "对圈选 DSL 做确定性校验，返回是否合法及全部错误码",
                ToolAccess.READ, false,
                Map.of("type", "object",
                        "properties", Map.of("dsl", Map.of("type", "object", "description", "人群圈选 DSL JSON")),
                        "required", List.of("dsl")));
        registry.register(def, input -> {
            SegmentDsl dsl;
            try {
                dsl = parseDsl(input.get("dsl"));
            } catch (DslParseException e) {
                return ToolResult.ok("DSL 解析失败", Map.of("valid", false, "parseError", e.getMessage(),
                        "errors", List.of()));
            }
            ValidationResult result = validator.validate(dsl);
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("valid", result.valid());
            data.put("errors", errorsView(result));
            return ToolResult.ok(result.valid() ? "校验通过" : "校验失败（" + result.errors().size() + " 个错误）", data);
        });
    }

    private static void registerEstimateSegment(ToolRegistry registry, SegmentValidator validator,
                                                SegmentEngine engine, List<SyntheticUser> dataset, int sampleSize) {
        ToolDefinition def = new ToolDefinition("estimate_segment",
                "校验并试算人群圈选：返回命中人数、可触达人数（受 maxReach 截断）与样本",
                ToolAccess.DRY_RUN, false,
                Map.of("type", "object",
                        "properties", Map.of("dsl", Map.of("type", "object", "description", "人群圈选 DSL JSON")),
                        "required", List.of("dsl")));
        registry.register(def, input -> {
            SegmentDsl dsl;
            try {
                dsl = parseDsl(input.get("dsl"));
            } catch (DslParseException e) {
                return ToolResult.ok("DSL 解析失败", Map.of("valid", false, "parseError", e.getMessage(),
                        "errors", List.of()));
            }
            ValidationResult validation = validator.validate(dsl);
            if (!validation.valid()) {
                Map<String, Object> data = new LinkedHashMap<>();
                data.put("valid", false);
                data.put("errors", errorsView(validation));
                return ToolResult.ok("校验失败，未执行试算", data);
            }
            SegmentEstimate estimate = engine.estimate(dsl, dataset, sampleSize);
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("valid", true);
            data.put("totalUsers", estimate.totalUsers());
            data.put("matchedCount", estimate.matchedCount());
            data.put("reachCount", estimate.reachCount());
            data.put("capped", estimate.capped());
            data.put("matchedRate", estimate.matchedRate());
            data.put("sample", estimate.sample().stream().map(MarketingTools::sampleView).toList());
            return ToolResult.ok("命中 " + estimate.matchedCount() + " 人，可触达 " + estimate.reachCount() + " 人", data);
        });
    }

    private static void registerSubmitSegmentPlan(ToolRegistry registry, SegmentValidator validator,
                                                  SegmentPlanRepository planRepository) {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("query", Map.of("type", "string", "description", "原始自然语言需求"));
        properties.put("dsl", Map.of("type", "object", "description", "已通过校验的圈选 DSL"));
        properties.put("estimatedCost", Map.of("type", "number", "description", "预估权益成本（元）"));
        properties.put("submittedBy", Map.of("type", "string", "description", "提交人"));
        ToolDefinition def = new ToolDefinition("submit_segment_plan",
                "提交营销圈选方案（写入操作，执行前必须经过人工审批）",
                ToolAccess.WRITE, true,
                Map.of("type", "object", "properties", properties,
                        "required", List.of("query", "dsl", "estimatedCost")));
        registry.register(def, input -> {
            SegmentDsl dsl;
            try {
                dsl = parseDsl(input.get("dsl"));
            } catch (DslParseException e) {
                return ToolResult.error("DSL 解析失败: " + e.getMessage());
            }
            ValidationResult validation = validator.validate(dsl);
            if (!validation.valid()) {
                return ToolResult.error("拒绝写入：DSL 未通过校验（" + validation.errors().size() + " 个错误）");
            }
            int matchedCount = intArg(input, "matchedCount", 0);
            int reachCount = intArg(input, "reachCount", matchedCount);
            double estimatedCost = input.get("estimatedCost") instanceof Number n ? n.doubleValue() : 0.0;
            String query = String.valueOf(input.get("query"));
            String submittedBy = input.get("submittedBy") == null ? "unknown" : String.valueOf(input.get("submittedBy"));
            String runId = input.get("runId") == null ? null : String.valueOf(input.get("runId"));
            SegmentPlan plan = planRepository.save(runId, query, SegmentDslParser.toJson(dsl), matchedCount,
                    reachCount, estimatedCost, submittedBy);
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("planId", plan.planId());
            data.put("status", plan.status());
            return ToolResult.ok("已提交圈选方案 " + plan.planId(), data);
        });
    }

    private static int intArg(Map<String, Object> input, String key, int defaultValue) {
        return input.get(key) instanceof Number n ? n.intValue() : defaultValue;
    }

    private static SegmentDsl parseDsl(Object raw) {
        if (raw == null) {
            throw new DslParseException("DSL 不能为空", null);
        }
        if (raw instanceof String s) {
            return SegmentDslParser.parse(s);
        }
        try {
            return MAPPER.convertValue(raw, SegmentDsl.class);
        } catch (IllegalArgumentException e) {
            throw new DslParseException("DSL JSON 解析失败: " + e.getMessage(), e);
        }
    }

    private static List<Map<String, Object>> errorsView(ValidationResult result) {
        List<Map<String, Object>> errors = new ArrayList<>();
        result.errors().forEach(err -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("code", err.code().name());
            item.put("path", err.path());
            item.put("message", err.message());
            errors.add(item);
        });
        return errors;
    }

    private static Map<String, Object> tagView(TagDefinition tag) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("name", tag.name());
        view.put("type", tag.type().name());
        view.put("description", tag.description());
        view.put("allowedValues", tag.allowedValues());
        view.put("min", tag.min());
        view.put("max", tag.max());
        view.put("queryable", tag.queryable());
        return view;
    }

    private static Map<String, Object> sampleView(SyntheticUser user) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("id", user.id());
        view.put("gender", user.gender());
        view.put("city", user.city());
        view.put("age", user.age());
        view.put("memberLevel", user.memberLevel());
        view.put("browseCategories30d", user.browseCategories30d());
        view.put("paidOrderCount7d", user.paidOrderCount7d());
        view.put("claimedCoupon7d", user.claimedCoupon7d());
        view.put("marketingOptOut", user.marketingOptOut());
        return view;
    }

    static String toJson(Object value) {
        try {
            return MAPPER.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("JSON 序列化失败", e);
        }
    }
}
