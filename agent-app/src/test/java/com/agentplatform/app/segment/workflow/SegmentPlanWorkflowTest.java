package com.agentplatform.app.segment.workflow;

import com.agentplatform.app.segment.ScriptedModelGateway;
import com.agentplatform.app.segment.SegmentAgent;
import com.agentplatform.core.workflow.InMemoryRunStore;
import com.agentplatform.core.workflow.WorkflowRegistry;
import com.agentplatform.core.workflow.WorkflowRun;
import com.agentplatform.core.workflow.WorkflowRunStatus;
import com.agentplatform.core.workflow.WorkflowRuntime;
import com.agentplatform.marketing.data.SyntheticDataGenerator;
import com.agentplatform.marketing.data.SyntheticUser;
import com.agentplatform.marketing.engine.SegmentEngine;
import com.agentplatform.marketing.guard.SegmentValidator;
import com.agentplatform.observe.SpanStatus;
import com.agentplatform.observe.TokenLedger;
import com.agentplatform.observe.TraceSpan;
import com.agentplatform.tools.ToolAccess;
import com.agentplatform.tools.ToolAuditEntry;
import com.agentplatform.tools.ToolRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/** 端到端验证「圈选方案提交」工作流：LLM → 工具试算 → 合规护栏 → HITL 审批 → WRITE 提交。 */
class SegmentPlanWorkflowTest {

    private static final String QUERY = "近30天浏览过母婴、还没下单、近7天未领券的上海女性";

    private static final String VALID_DSL = """
            {"version":"1.0","logic":"AND","conditions":[
              {"tag":"user.gender","op":"EQ","value":"F"},
              {"tag":"user.city","op":"IN","value":["上海"]},
              {"tag":"behavior.browse_category_30d","op":"CONTAINS","value":"母婴"},
              {"tag":"order.paid_order_count_7d","op":"EQ","value":0},
              {"tag":"coupon.claimed_7d","op":"EQ","value":0}
            ],"maxReach":100000}
            """;

    private static final String INVALID_DSL = VALID_DSL.replace("\"value\":\"F\"", "\"value\":\"女\"");

    private static final List<SyntheticUser> DATASET = new SyntheticDataGenerator().generate(5_000, 42L);

    private ScriptedModelGateway gateway;
    private ToolRegistry tools;
    private SegmentPlanRepository plans;
    private TokenLedger ledger;
    private WorkflowRuntime runtime;

    @BeforeEach
    void setUp() {
        setUpWithPolicy(PlanPolicy.defaults(), 3);
    }

    private void setUpWithPolicy(PlanPolicy policy, int maxAttempts) {
        gateway = new ScriptedModelGateway();
        plans = new SegmentPlanRepository();
        ledger = new TokenLedger();
        SegmentValidator validator = new SegmentValidator();
        SegmentEngine engine = new SegmentEngine(validator);
        tools = new ToolRegistry();
        MarketingTools.register(tools, validator, engine, DATASET, 5, plans);
        SegmentAgent segmentAgent = SegmentAgent.create(gateway, DATASET, maxAttempts, 5);
        WorkflowRegistry registry = new WorkflowRegistry();
        registry.register(SegmentPlanWorkflowFactory.create(segmentAgent, tools, policy));
        runtime = new WorkflowRuntime(registry, new InMemoryRunStore(), ledger);
    }

    @Test
    void pausesForApprovalThenApprovesAndSubmitsPlan() {
        gateway.thenRespond(INVALID_DSL).thenRespond(VALID_DSL);

        WorkflowRun waiting = runtime.start(SegmentPlanWorkflowFactory.WORKFLOW_NAME, Map.of("query", QUERY));

        assertThat(waiting.status()).isEqualTo(WorkflowRunStatus.WAITING_APPROVAL);
        assertThat(waiting.spans()).extracting(TraceSpan::nodeId, TraceSpan::nodeType, TraceSpan::status)
                .containsExactly(
                        tuple("generate_dsl", "LLM", SpanStatus.OK),
                        tuple("estimate_segment", "TOOL", SpanStatus.OK),
                        tuple("guard_check", "GUARD", SpanStatus.OK),
                        tuple("request_approval", "APPROVAL", SpanStatus.WAITING));
        TraceSpan llmSpan = waiting.spans().get(0);
        assertThat(llmSpan.attributes()).containsEntry("model", "scripted-model")
                .containsEntry("attempts", 2).containsEntry("selfRepaired", true)
                .containsEntry("inputTokens", 200).containsEntry("outputTokens", 100);
        TraceSpan toolSpan = waiting.spans().get(1);
        assertThat(toolSpan.attributes()).containsEntry("tool", "estimate_segment")
                .containsEntry("access", "DRY_RUN").containsEntry("capped", false);
        int reachCount = ((Number) toolSpan.attributes().get("reachCount")).intValue();
        assertThat(reachCount).isPositive();
        TraceSpan guardSpan = waiting.spans().get(2);
        assertThat(guardSpan.attributes()).containsEntry("passed", true)
                .containsEntry("reachCount", reachCount)
                .containsEntry("estimatedCost", reachCount * 0.5);
        assertThat(waiting.totalInputTokens()).isEqualTo(200);
        assertThat(waiting.totalOutputTokens()).isEqualTo(100);
        assertThat(ledger.entries()).hasSize(1);
        assertThat(ledger.entries().get(0).runId()).isEqualTo(waiting.runId());

        assertThat(waiting.pendingApproval()).isNotNull();
        assertThat(waiting.pendingApproval().title()).isEqualTo("提交营销圈选方案审批");
        assertThat(waiting.pendingApproval().summary()).contains("预计命中").contains("可触达").contains("预估权益成本");
        assertThat(waiting.pendingApproval().details())
                .containsEntry("query", QUERY)
                .containsEntry("reachCount", reachCount)
                .containsEntry("estimatedCost", reachCount * 0.5)
                .containsKey("dsl");
        assertThat(waiting.context()).containsKeys("dsl", "dslJson", "attempts", "estimate", "estimatedCost", "guardPolicy");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> attempts = (List<Map<String, Object>>) waiting.context().get("attempts");
        assertThat(attempts).hasSize(2);
        assertThat(attempts.get(0)).containsEntry("valid", false)
                .containsEntry("validationErrorCodes", List.of("VALUE_NOT_ALLOWED"));
        assertThat(attempts.get(1)).containsEntry("valid", true);

        WorkflowRun approved = runtime.approve(waiting.runId(), "运营小王", "同意投放");

        assertThat(approved.status()).isEqualTo(WorkflowRunStatus.COMPLETED);
        assertThat(approved.spans()).extracting(TraceSpan::nodeId, TraceSpan::nodeType, TraceSpan::status)
                .containsExactly(
                        tuple("generate_dsl", "LLM", SpanStatus.OK),
                        tuple("estimate_segment", "TOOL", SpanStatus.OK),
                        tuple("guard_check", "GUARD", SpanStatus.OK),
                        tuple("request_approval", "APPROVAL", SpanStatus.WAITING),
                        tuple("request_approval", "HUMAN", SpanStatus.OK),
                        tuple("submit_plan", "TOOL", SpanStatus.OK));
        TraceSpan humanSpan = approved.spans().get(4);
        assertThat(humanSpan.attributes()).containsEntry("approved", true)
                .containsEntry("actor", "运营小王").containsEntry("comment", "同意投放");
        TraceSpan submitSpan = approved.spans().get(5);
        assertThat(submitSpan.attributes()).containsEntry("tool", "submit_segment_plan")
                .containsEntry("access", "WRITE").containsEntry("approvedBy", "运营小王")
                .containsEntry("status", "SUBMITTED");
        String planId = String.valueOf(submitSpan.attributes().get("planId"));
        assertThat(planId).startsWith("PLAN-");

        @SuppressWarnings("unchecked")
        Map<String, Object> planInContext = (Map<String, Object>) approved.context().get("plan");
        assertThat(planInContext).containsEntry("planId", planId);
        assertThat(approved.pendingApproval()).isNull();
        assertThat(approved.totalInputTokens()).isEqualTo(200);

        SegmentPlan plan = plans.find(planId).orElseThrow();
        assertThat(plan.runId()).isEqualTo(waiting.runId());
        assertThat(plan.query()).isEqualTo(QUERY);
        assertThat(plan.reachCount()).isEqualTo(reachCount);
        assertThat(plan.estimatedCost()).isEqualTo(reachCount * 0.5);
        assertThat(plan.submittedBy()).isEqualTo("运营小王");
        assertThat(plan.status()).isEqualTo("SUBMITTED");

        List<ToolAuditEntry> audit = tools.auditLogByRun(waiting.runId());
        assertThat(audit).extracting(ToolAuditEntry::toolName, ToolAuditEntry::access, ToolAuditEntry::actor, ToolAuditEntry::success)
                .containsExactly(
                        tuple("estimate_segment", ToolAccess.DRY_RUN, "system:agent", true),
                        tuple("submit_segment_plan", ToolAccess.WRITE, "human:运营小王", true));
        assertThat(ledger.entries()).hasSize(1);
    }

    @Test
    void rejectEndsWorkflowWithoutWritingPlan() {
        gateway.thenRespond(VALID_DSL);
        WorkflowRun waiting = runtime.start(SegmentPlanWorkflowFactory.WORKFLOW_NAME, Map.of("query", QUERY));

        WorkflowRun rejected = runtime.reject(waiting.runId(), "审批人老李", "预算需要再评估");

        assertThat(rejected.status()).isEqualTo(WorkflowRunStatus.REJECTED);
        assertThat(rejected.spans()).hasSize(5);
        assertThat(rejected.spans().get(4).nodeType()).isEqualTo("HUMAN");
        assertThat(rejected.spans().get(4).attributes()).containsEntry("approved", false)
                .containsEntry("actor", "审批人老李");
        assertThat(rejected.spans()).noneMatch(s -> s.nodeId().equals("submit_plan"));
        assertThat(rejected.errorMessage()).contains("审批被拒绝").contains("预算需要再评估");
        assertThat(plans.findAll()).isEmpty();
        assertThat(tools.auditLog()).extracting(ToolAuditEntry::toolName).containsExactly("estimate_segment");
        assertThat(rejected.context()).doesNotContainKey("plan");
    }

    @Test
    void guardRejectsPlanOverBudgetBeforeApproval() {
        setUpWithPolicy(new PlanPolicy(1000.0, 100.0), 3);
        gateway.thenRespond(VALID_DSL);

        WorkflowRun failed = runtime.start(SegmentPlanWorkflowFactory.WORKFLOW_NAME, Map.of("query", QUERY));

        assertThat(failed.status()).isEqualTo(WorkflowRunStatus.FAILED);
        assertThat(failed.errorMessage()).contains("合规护栏拦截").contains("超过预算上限");
        assertThat(failed.spans()).extracting(TraceSpan::nodeId, TraceSpan::status)
                .containsExactly(
                        tuple("generate_dsl", SpanStatus.OK),
                        tuple("estimate_segment", SpanStatus.OK),
                        tuple("guard_check", SpanStatus.FAILED));
        assertThat(failed.pendingApproval()).isNull();
        assertThat(plans.findAll()).isEmpty();
        assertThat(tools.auditLog()).extracting(ToolAuditEntry::toolName).containsExactly("estimate_segment");
    }

    @Test
    void generationFailureEndsWorkflowBeforeToolsRun() {
        setUpWithPolicy(PlanPolicy.defaults(), 2);
        gateway.thenRespond(INVALID_DSL).thenRespond(INVALID_DSL);

        WorkflowRun failed = runtime.start(SegmentPlanWorkflowFactory.WORKFLOW_NAME, Map.of("query", QUERY));

        assertThat(failed.status()).isEqualTo(WorkflowRunStatus.FAILED);
        assertThat(failed.errorMessage()).contains("圈选 DSL 生成失败").contains("VALIDATION_FAILED");
        assertThat(failed.spans()).hasSize(1);
        TraceSpan span = failed.spans().get(0);
        assertThat(span.nodeId()).isEqualTo("generate_dsl");
        assertThat(span.status()).isEqualTo(SpanStatus.FAILED);
        assertThat(span.attributes()).containsEntry("attempts", 2).containsEntry("failureReason", "VALIDATION_FAILED")
                .containsEntry("inputTokens", 200);
        assertThat(failed.totalInputTokens()).isEqualTo(200);
        assertThat(failed.totalOutputTokens()).isEqualTo(100);
        assertThat(ledger.entries()).hasSize(1);
        assertThat(tools.auditLog()).isEmpty();
        assertThat(gateway.calls()).hasSize(2);
    }
}
