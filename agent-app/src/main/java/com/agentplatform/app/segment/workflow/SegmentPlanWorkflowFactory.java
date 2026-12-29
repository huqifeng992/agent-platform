package com.agentplatform.app.segment.workflow;

import com.agentplatform.app.segment.SegmentAgent;
import com.agentplatform.app.segment.SegmentAgentResult;
import com.agentplatform.app.segment.SegmentAttempt;
import com.agentplatform.core.workflow.FunctionalNode;
import com.agentplatform.core.workflow.NodeResult;
import com.agentplatform.core.workflow.PendingApproval;
import com.agentplatform.core.workflow.WorkflowContext;
import com.agentplatform.core.workflow.WorkflowDefinition;
import com.agentplatform.marketing.dsl.SegmentDsl;
import com.agentplatform.marketing.dsl.SegmentDslParser;
import com.agentplatform.marketing.guard.ValidationError;
import com.agentplatform.tools.ToolInvocationContext;
import com.agentplatform.tools.ToolRegistry;
import com.agentplatform.tools.ToolResult;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 「圈选方案提交」工作流定义。
 *
 * <pre>
 * generate_dsl (LLM) → estimate_segment (TOOL/DRY_RUN) → guard_check (GUARD)
 *   → request_approval (APPROVAL, 暂停等待人工)
 *   → [审批通过] submit_plan (TOOL/WRITE) → COMPLETED
 *   → [审批拒绝] REJECTED
 * </pre>
 */
public final class SegmentPlanWorkflowFactory {

    public static final String WORKFLOW_NAME = "segment-plan";

    public static final String KEY_QUERY = "query";
    public static final String KEY_DSL = "dsl";
    public static final String KEY_DSL_JSON = "dslJson";
    public static final String KEY_ATTEMPTS = "attempts";
    public static final String KEY_ESTIMATE = "estimate";
    public static final String KEY_ESTIMATED_COST = "estimatedCost";
    public static final String KEY_GUARD_POLICY = "guardPolicy";
    public static final String KEY_APPROVAL = "approval";
    public static final String KEY_PLAN = "plan";

    private SegmentPlanWorkflowFactory() {
    }

    public static WorkflowDefinition create(SegmentAgent segmentAgent, ToolRegistry toolRegistry, PlanPolicy policy) {
        return new WorkflowDefinition(WORKFLOW_NAME, List.of(
                generateDslNode(segmentAgent),
                estimateSegmentNode(toolRegistry),
                guardCheckNode(policy),
                requestApprovalNode(),
                submitPlanNode(toolRegistry)));
    }

    private static FunctionalNode generateDslNode(SegmentAgent segmentAgent) {
        return new FunctionalNode("generate_dsl", "LLM", ctx -> {
            String query = ctx.requireString(KEY_QUERY);
            SegmentAgentResult result = segmentAgent.generate(query);

            Map<String, Object> attrs = new LinkedHashMap<>();
            attrs.put("model", result.modelName());
            attrs.put("inputTokens", result.totalInputTokens());
            attrs.put("outputTokens", result.totalOutputTokens());
            attrs.put("attempts", result.attemptCount());
            attrs.put("selfRepaired", result.attemptCount() > 1);

            if (!result.success()) {
                attrs.put("failureReason", result.failureReason().name());
                return NodeResult.fail("圈选 DSL 生成失败（" + result.failureReason() + "）: " + result.errorMessage(), attrs);
            }

            SegmentDsl dsl = result.dsl();
            ctx.put(KEY_DSL, dsl);
            ctx.put(KEY_DSL_JSON, SegmentDslParser.toJson(dsl));
            ctx.put(KEY_ATTEMPTS, attemptsSummary(result.attempts()));
            return NodeResult.proceed(attrs);
        });
    }

    private static List<Map<String, Object>> attemptsSummary(List<SegmentAttempt> attempts) {
        List<Map<String, Object>> summary = new ArrayList<>();
        for (SegmentAttempt attempt : attempts) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("attempt", attempt.attempt());
            item.put("valid", attempt.valid());
            item.put("parseError", attempt.parseError());
            item.put("validationErrorCodes", attempt.validationErrors().stream()
                    .map(ValidationError::code).map(Enum::name).toList());
            summary.add(item);
        }
        return summary;
    }

    private static FunctionalNode estimateSegmentNode(ToolRegistry toolRegistry) {
        return new FunctionalNode("estimate_segment", "TOOL", ctx -> {
            String dslJson = ctx.requireString(KEY_DSL_JSON);
            ToolResult result = toolRegistry.invoke("estimate_segment", Map.of("dsl", dslJson),
                    new ToolInvocationContext(ctx.runId(), "system:agent"));

            Map<String, Object> attrs = new LinkedHashMap<>();
            attrs.put("tool", "estimate_segment");
            attrs.put("access", "DRY_RUN");
            if (!result.success()) {
                return NodeResult.fail("试算工具执行失败: " + result.error(), attrs);
            }
            Map<String, Object> data = new LinkedHashMap<>(result.data());
            if (!Boolean.TRUE.equals(data.get("valid"))) {
                return NodeResult.fail("试算前置校验未通过", attrs);
            }
            ctx.put(KEY_ESTIMATE, data);
            attrs.put("matchedCount", data.get("matchedCount"));
            attrs.put("reachCount", data.get("reachCount"));
            attrs.put("capped", data.get("capped"));
            return NodeResult.proceed(attrs);
        });
    }

    @SuppressWarnings("unchecked")
    private static FunctionalNode guardCheckNode(PlanPolicy policy) {
        return new FunctionalNode("guard_check", "GUARD", ctx -> {
            Map<String, Object> estimate = ctx.require(KEY_ESTIMATE, Map.class);
            int reachCount = ((Number) estimate.get("reachCount")).intValue();
            double estimatedCost = Math.round(reachCount * policy.unitCostYuan() * 100.0) / 100.0;

            Map<String, Object> attrs = new LinkedHashMap<>();
            attrs.put("reachCount", reachCount);
            attrs.put("estimatedCost", estimatedCost);
            attrs.put("unitCostYuan", policy.unitCostYuan());
            attrs.put("budgetCapYuan", policy.budgetCapYuan());

            if (reachCount <= 0) {
                return NodeResult.fail("合规护栏拦截：圈选命中 0 人，无法提交投放方案", attrs);
            }
            if (estimatedCost > policy.budgetCapYuan()) {
                return NodeResult.fail(String.format(Locale.ROOT,
                        "合规护栏拦截：预估权益成本 ¥%.2f 超过预算上限 ¥%.2f", estimatedCost, policy.budgetCapYuan()), attrs);
            }

            ctx.put(KEY_ESTIMATED_COST, estimatedCost);
            Map<String, Object> guardInfo = new LinkedHashMap<>();
            guardInfo.put("unitCostYuan", policy.unitCostYuan());
            guardInfo.put("budgetCapYuan", policy.budgetCapYuan());
            guardInfo.put("passed", true);
            ctx.put(KEY_GUARD_POLICY, guardInfo);

            attrs.put("passed", true);
            return NodeResult.proceed(attrs);
        });
    }

    @SuppressWarnings("unchecked")
    private static FunctionalNode requestApprovalNode() {
        return new FunctionalNode("request_approval", "APPROVAL", ctx -> {
            String query = ctx.requireString(KEY_QUERY);
            String dslJson = ctx.requireString(KEY_DSL_JSON);
            Map<String, Object> estimate = ctx.require(KEY_ESTIMATE, Map.class);
            double estimatedCost = ((Number) ctx.require(KEY_ESTIMATED_COST, Number.class)).doubleValue();
            int reachCount = ((Number) estimate.get("reachCount")).intValue();

            Map<String, Object> details = new LinkedHashMap<>();
            details.put("query", query);
            details.put("dsl", ctx.get(KEY_DSL));
            details.put("dslJson", dslJson);
            details.put("matchedCount", estimate.get("matchedCount"));
            details.put("reachCount", reachCount);
            details.put("capped", estimate.get("capped"));
            details.put("estimatedCost", estimatedCost);
            details.put("guardPolicy", ctx.get(KEY_GUARD_POLICY));

            String summary = String.format(Locale.ROOT,
                    "预计命中 %d 人，可触达 %d 人，预估权益成本 ¥%.2f，请确认是否提交投放方案",
                    ((Number) estimate.get("matchedCount")).intValue(), reachCount, estimatedCost);
            PendingApproval approval = new PendingApproval("request_approval",
                    "提交营销圈选方案审批", summary, details, System.currentTimeMillis());

            Map<String, Object> attrs = new LinkedHashMap<>();
            attrs.put("title", approval.title());
            attrs.put("reachCount", reachCount);
            attrs.put("estimatedCost", estimatedCost);
            return NodeResult.waitApproval(approval, attrs);
        });
    }

    @SuppressWarnings("unchecked")
    private static FunctionalNode submitPlanNode(ToolRegistry toolRegistry) {
        return new FunctionalNode("submit_plan", "TOOL", ctx -> {
            String query = ctx.requireString(KEY_QUERY);
            String dslJson = ctx.requireString(KEY_DSL_JSON);
            Map<String, Object> estimate = ctx.require(KEY_ESTIMATE, Map.class);
            double estimatedCost = ((Number) ctx.require(KEY_ESTIMATED_COST, Number.class)).doubleValue();

            String approvedBy = "unknown";
            Object approvalObj = ctx.get(KEY_APPROVAL);
            if (approvalObj instanceof Map<?, ?> approval && approval.get("actor") != null) {
                approvedBy = String.valueOf(approval.get("actor"));
            }

            Map<String, Object> input = new LinkedHashMap<>();
            input.put("runId", ctx.runId());
            input.put("query", query);
            input.put("dsl", dslJson);
            input.put("estimatedCost", estimatedCost);
            input.put("matchedCount", estimate.get("matchedCount"));
            input.put("reachCount", estimate.get("reachCount"));
            input.put("submittedBy", approvedBy);

            ToolResult result = toolRegistry.invoke("submit_segment_plan", input,
                    new ToolInvocationContext(ctx.runId(), "human:" + approvedBy));

            Map<String, Object> attrs = new LinkedHashMap<>();
            attrs.put("tool", "submit_segment_plan");
            attrs.put("access", "WRITE");
            attrs.put("approvedBy", approvedBy);
            if (!result.success()) {
                return NodeResult.fail("提交方案失败: " + result.error(), attrs);
            }
            Map<String, Object> plan = new LinkedHashMap<>(result.data());
            ctx.put(KEY_PLAN, plan);
            attrs.put("planId", plan.get("planId"));
            attrs.put("status", plan.get("status"));
            return NodeResult.proceed(attrs);
        });
    }
}
