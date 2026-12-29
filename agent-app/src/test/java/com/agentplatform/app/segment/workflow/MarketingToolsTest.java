package com.agentplatform.app.segment.workflow;

import com.agentplatform.marketing.data.SyntheticDataGenerator;
import com.agentplatform.marketing.engine.SegmentEngine;
import com.agentplatform.marketing.guard.SegmentValidator;
import com.agentplatform.tools.ToolAccess;
import com.agentplatform.tools.ToolInvocationContext;
import com.agentplatform.tools.ToolRegistry;
import com.agentplatform.tools.ToolResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

class MarketingToolsTest {

    private static final String VALID_DSL = """
            {"version":"1.0","logic":"AND","conditions":[
              {"tag":"user.gender","op":"EQ","value":"F"},
              {"tag":"user.city","op":"IN","value":["上海"]},
              {"tag":"behavior.browse_category_30d","op":"CONTAINS","value":"母婴"}
            ],"maxReach":100000}
            """;

    private static final String INVALID_DSL = VALID_DSL.replace("\"value\":\"F\"", "\"value\":\"女\"");

    private ToolRegistry tools;
    private SegmentPlanRepository plans;

    @BeforeEach
    void setUp() {
        SegmentValidator validator = new SegmentValidator();
        SegmentEngine engine = new SegmentEngine(validator);
        plans = new SegmentPlanRepository();
        tools = new ToolRegistry();
        MarketingTools.register(tools, validator, engine, new SyntheticDataGenerator().generate(2_000, 42L), 5, plans);
    }

    private ToolResult call(String name, Map<String, Object> input) {
        return tools.invoke(name, input, new ToolInvocationContext("run-test", "system:agent"));
    }

    @Test
    void registersFiveToolsWithAccessLevels() {
        assertThat(tools.definitions()).extracting(t -> t.name(), t -> t.access(), t -> t.requiresApproval())
                .containsExactly(
                        tuple("list_tags", ToolAccess.READ, false),
                        tuple("get_tag_detail", ToolAccess.READ, false),
                        tuple("validate_segment", ToolAccess.READ, false),
                        tuple("estimate_segment", ToolAccess.DRY_RUN, false),
                        tuple("submit_segment_plan", ToolAccess.WRITE, true));
    }

    @Test
    void listTagsReturnsFullCatalog() {
        ToolResult result = call("list_tags", Map.of());

        assertThat(result.success()).isTrue();
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> tags = (List<Map<String, Object>>) result.data().get("tags");
        assertThat(tags).hasSize(14);
        assertThat(tags.get(0)).containsEntry("name", "user.gender").containsEntry("type", "ENUM");
        assertThat(tags.get(13)).containsEntry("name", "risk.blacklist").containsEntry("queryable", false);
    }

    @Test
    void getTagDetailReturnsMetadataOrError() {
        ToolResult found = call("get_tag_detail", Map.of("tag", "user.gender"));
        assertThat(found.success()).isTrue();
        assertThat(found.data()).containsEntry("type", "ENUM");
        assertThat(String.valueOf(found.data().get("allowedValues"))).contains("F", "M", "UNKNOWN");

        ToolResult missing = call("get_tag_detail", Map.of("tag", "user.income"));
        assertThat(missing.success()).isFalse();
        assertThat(missing.error()).contains("标签不存在");
    }

    @Test
    void validateSegmentReportsValidAndInvalidDsl() {
        ToolResult valid = call("validate_segment", Map.of("dsl", VALID_DSL));
        assertThat(valid.success()).isTrue();
        assertThat(valid.data()).containsEntry("valid", true);
        assertThat((List<?>) valid.data().get("errors")).isEmpty();

        ToolResult invalid = call("validate_segment", Map.of("dsl", INVALID_DSL));
        assertThat(invalid.success()).isTrue();
        assertThat(invalid.data()).containsEntry("valid", false);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> errors = (List<Map<String, Object>>) invalid.data().get("errors");
        assertThat(errors).hasSize(1);
        assertThat(errors.get(0)).containsEntry("code", "VALUE_NOT_ALLOWED")
                .containsEntry("path", "conditions[0].value");

        ToolResult malformed = call("validate_segment", Map.of("dsl", "not-json"));
        assertThat(malformed.success()).isTrue();
        assertThat(malformed.data()).containsEntry("valid", false);
        assertThat(malformed.data().get("parseError")).isNotNull();
    }

    @Test
    void estimateSegmentReturnsCountsAndSample() {
        ToolResult result = call("estimate_segment", Map.of("dsl", VALID_DSL));

        assertThat(result.success()).isTrue();
        assertThat(result.data()).containsEntry("valid", true)
                .containsEntry("totalUsers", 2000)
                .containsEntry("capped", false);
        int matched = ((Number) result.data().get("matchedCount")).intValue();
        assertThat(matched).isPositive();
        assertThat(result.data()).containsEntry("reachCount", matched);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> sample = (List<Map<String, Object>>) result.data().get("sample");
        assertThat(sample).hasSize(5);
        assertThat(sample.get(0)).containsEntry("gender", "F").containsEntry("city", "上海");
        assertThat(result.text()).contains("命中 " + matched + " 人");
    }

    @Test
    void estimateSegmentDoesNotRunForInvalidDsl() {
        ToolResult result = call("estimate_segment", Map.of("dsl", INVALID_DSL));

        assertThat(result.success()).isTrue();
        assertThat(result.data()).containsEntry("valid", false);
        assertThat(result.data()).doesNotContainKey("matchedCount");
    }

    @Test
    void submitSegmentPlanPersistsPlanAndAudits() {
        ToolResult result = tools.invoke("submit_segment_plan", Map.of(
                "runId", "run-abc",
                "query", "上海母婴女性",
                "dsl", VALID_DSL,
                "matchedCount", 42,
                "reachCount", 40,
                "estimatedCost", 20.0,
                "submittedBy", "alice"
        ), new ToolInvocationContext("run-abc", "human:alice"));

        assertThat(result.success()).isTrue();
        assertThat(result.data()).containsEntry("planId", "PLAN-0001").containsEntry("status", "SUBMITTED");
        SegmentPlan plan = plans.find("PLAN-0001").orElseThrow();
        assertThat(plan.runId()).isEqualTo("run-abc");
        assertThat(plan.query()).isEqualTo("上海母婴女性");
        assertThat(plan.matchedCount()).isEqualTo(42);
        assertThat(plan.reachCount()).isEqualTo(40);
        assertThat(plan.estimatedCost()).isEqualTo(20.0);
        assertThat(plan.submittedBy()).isEqualTo("alice");
        assertThat(plan.status()).isEqualTo("SUBMITTED");
        assertThat(tools.auditLog()).anySatisfy(entry -> {
            assertThat(entry.toolName()).isEqualTo("submit_segment_plan");
            assertThat(entry.access()).isEqualTo(ToolAccess.WRITE);
            assertThat(entry.actor()).isEqualTo("human:alice");
            assertThat(entry.success()).isTrue();
        });
    }

    @Test
    void submitSegmentPlanRefusesInvalidDsl() {
        ToolResult result = call("submit_segment_plan", Map.of(
                "query", "q", "dsl", INVALID_DSL, "estimatedCost", 1.0));

        assertThat(result.success()).isFalse();
        assertThat(result.error()).contains("拒绝写入");
        assertThat(plans.findAll()).isEmpty();
    }
}
