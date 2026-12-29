package com.agentplatform.core.workflow;

import com.agentplatform.observe.SpanStatus;
import com.agentplatform.observe.TokenLedger;
import com.agentplatform.observe.TokenUsageEntry;
import com.agentplatform.observe.TraceSpan;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

class WorkflowRuntimeTest {

    private WorkflowRegistry registry;
    private InMemoryRunStore runStore;
    private TokenLedger ledger;
    private WorkflowRuntime runtime;

    @BeforeEach
    void setUp() {
        registry = new WorkflowRegistry();
        runStore = new InMemoryRunStore();
        ledger = new TokenLedger();
        runtime = new WorkflowRuntime(registry, runStore, ledger);
    }

    private static Map<String, Object> llmAttrs(String model, int in, int out) {
        Map<String, Object> attrs = new LinkedHashMap<>();
        attrs.put("model", model);
        attrs.put("inputTokens", in);
        attrs.put("outputTokens", out);
        return attrs;
    }

    @Test
    void completesLinearWorkflowWithSpansAndTokens() {
        List<String> executed = new ArrayList<>();
        registry.register(new WorkflowDefinition("demo", List.of(
                new FunctionalNode("llm_step", "LLM", ctx -> {
                    executed.add("llm_step");
                    ctx.put("llmOut", "ok-" + ctx.runId().substring(0, 4));
                    return NodeResult.proceed(llmAttrs("m1", 100, 20));
                }),
                new FunctionalNode("tool_step", "TOOL", ctx -> {
                    executed.add("tool_step");
                    ctx.put("toolOut", "estimated");
                    return NodeResult.proceed(Map.of("tool", "estimate_segment"));
                }),
                new FunctionalNode("guard_step", "GUARD", ctx -> {
                    executed.add("guard_step");
                    return NodeResult.proceed();
                }))));

        WorkflowRun run = runtime.start("demo", Map.of("query", "上海女性"));

        assertThat(run.status()).isEqualTo(WorkflowRunStatus.COMPLETED);
        assertThat(executed).containsExactly("llm_step", "tool_step", "guard_step");
        assertThat(run.context()).containsEntry("query", "上海女性").containsEntry("toolOut", "estimated");
        assertThat((String) run.context().get("llmOut")).startsWith("ok-run-");
        assertThat(run.spans()).extracting(TraceSpan::spanId, TraceSpan::nodeId, TraceSpan::nodeType, TraceSpan::status)
                .containsExactly(
                        tuple("span-1", "llm_step", "LLM", SpanStatus.OK),
                        tuple("span-2", "tool_step", "TOOL", SpanStatus.OK),
                        tuple("span-3", "guard_step", "GUARD", SpanStatus.OK));
        assertThat(run.spans().get(0).attributes()).containsEntry("model", "m1");
        assertThat(run.spans().get(0).latencyMs()).isGreaterThanOrEqualTo(0);
        assertThat(run.totalInputTokens()).isEqualTo(100);
        assertThat(run.totalOutputTokens()).isEqualTo(20);
        assertThat(run.pendingApproval()).isNull();
        assertThat(run.errorMessage()).isNull();
        assertThat(run.waitingNodeId()).isNull();

        List<TokenUsageEntry> entries = ledger.entries();
        assertThat(entries).hasSize(1);
        assertThat(entries.get(0).runId()).isEqualTo(run.runId());
        assertThat(entries.get(0).nodeId()).isEqualTo("llm_step");
        assertThat(entries.get(0).model()).isEqualTo("m1");
        assertThat(entries.get(0).inputTokens()).isEqualTo(100);
        assertThat(entries.get(0).outputTokens()).isEqualTo(20);

        assertThat(runtime.requireRun(run.runId())).isEqualTo(run);
        assertThatThrownBy(() -> run.context().put("x", "y")).isInstanceOf(UnsupportedOperationException.class);
    }

    private WorkflowDefinition approvalWorkflow(List<String> executed) {
        return new WorkflowDefinition("approval-demo", List.of(
                new FunctionalNode("prepare", "LLM", ctx -> {
                    executed.add("prepare");
                    ctx.put("prepared", true);
                    return NodeResult.proceed(llmAttrs("m", 50, 10));
                }),
                new FunctionalNode("ask", "APPROVAL", ctx -> {
                    executed.add("ask");
                    PendingApproval approval = new PendingApproval("ask", "提交审批", "请确认方案",
                            Map.of("amount", 123), System.currentTimeMillis());
                    return NodeResult.waitApproval(approval, Map.of("title", approval.title()));
                }),
                new FunctionalNode("finalize", "TOOL", ctx -> {
                    executed.add("finalize");
                    @SuppressWarnings("unchecked")
                    Map<String, Object> approval = (Map<String, Object>) ctx.get("approval");
                    ctx.put("finalActor", approval.get("actor"));
                    ctx.put("finalized", true);
                    return NodeResult.proceed(Map.of("tool", "submit_segment_plan"));
                })));
    }

    @Test
    void pausesForApprovalAndResumesOnApprove() {
        List<String> executed = Collections.synchronizedList(new ArrayList<>());
        registry.register(approvalWorkflow(executed));

        WorkflowRun waiting = runtime.start("approval-demo", Map.of("query", "q"));

        assertThat(waiting.status()).isEqualTo(WorkflowRunStatus.WAITING_APPROVAL);
        assertThat(executed).containsExactly("prepare", "ask");
        assertThat(waiting.waitingNodeId()).isEqualTo("ask");
        assertThat(waiting.pendingApproval()).isNotNull();
        assertThat(waiting.pendingApproval().nodeId()).isEqualTo("ask");
        assertThat(waiting.pendingApproval().title()).isEqualTo("提交审批");
        assertThat(waiting.pendingApproval().summary()).isEqualTo("请确认方案");
        assertThat(waiting.pendingApproval().details()).containsEntry("amount", 123);
        assertThat(waiting.spans()).extracting(TraceSpan::nodeId, TraceSpan::status)
                .containsExactly(tuple("prepare", SpanStatus.OK), tuple("ask", SpanStatus.WAITING));
        assertThat(waiting.spans().get(1).attributes()).containsEntry("title", "提交审批");
        assertThat(waiting.totalInputTokens()).isEqualTo(50);
        assertThat(waiting.totalOutputTokens()).isEqualTo(10);
        assertThat(waiting.isFinished()).isFalse();

        WorkflowRun approved = runtime.approve(waiting.runId(), "alice", "同意提交");

        assertThat(approved.status()).isEqualTo(WorkflowRunStatus.COMPLETED);
        assertThat(executed).containsExactly("prepare", "ask", "finalize");
        assertThat(approved.spans()).hasSize(4);
        TraceSpan human = approved.spans().get(2);
        assertThat(human.nodeId()).isEqualTo("ask");
        assertThat(human.nodeType()).isEqualTo("HUMAN");
        assertThat(human.status()).isEqualTo(SpanStatus.OK);
        assertThat(human.attributes())
                .containsEntry("approved", true)
                .containsEntry("actor", "alice")
                .containsEntry("comment", "同意提交");
        assertThat((Long) human.attributes().get("waitedMs")).isGreaterThanOrEqualTo(0L);
        TraceSpan finalSpan = approved.spans().get(3);
        assertThat(finalSpan.nodeId()).isEqualTo("finalize");
        assertThat(finalSpan.status()).isEqualTo(SpanStatus.OK);
        assertThat(finalSpan.attributes()).containsEntry("tool", "submit_segment_plan");

        assertThat(approved.context()).containsEntry("prepared", true)
                .containsEntry("finalActor", "alice").containsEntry("finalized", true);
        @SuppressWarnings("unchecked")
        Map<String, Object> approvalRecord = (Map<String, Object>) approved.context().get("approval");
        assertThat(approvalRecord).containsEntry("approved", true).containsEntry("actor", "alice");
        assertThat(approved.pendingApproval()).isNull();
        assertThat(approved.waitingNodeId()).isNull();
        assertThat(approved.totalInputTokens()).isEqualTo(50);
        assertThat(approved.totalOutputTokens()).isEqualTo(10);
        assertThat(ledger.entries()).hasSize(1);
        assertThat(runtime.requireRun(waiting.runId())).isEqualTo(approved);
    }

    @Test
    void rejectsEndsRunWithoutExecutingNextNode() {
        List<String> executed = new ArrayList<>();
        registry.register(approvalWorkflow(executed));
        WorkflowRun waiting = runtime.start("approval-demo", Map.of("query", "q"));

        WorkflowRun rejected = runtime.reject(waiting.runId(), "bob", "预算过高");

        assertThat(rejected.status()).isEqualTo(WorkflowRunStatus.REJECTED);
        assertThat(executed).containsExactly("prepare", "ask");
        assertThat(rejected.spans()).hasSize(3);
        TraceSpan human = rejected.spans().get(2);
        assertThat(human.nodeType()).isEqualTo("HUMAN");
        assertThat(human.attributes()).containsEntry("approved", false).containsEntry("actor", "bob");
        assertThat(rejected.errorMessage()).contains("审批被拒绝").contains("预算过高");
        assertThat(rejected.context()).doesNotContainKey("finalized");
        assertThat(rejected.pendingApproval()).isNull();
        assertThat(rejected.waitingNodeId()).isNull();
        assertThat(rejected.totalInputTokens()).isEqualTo(50);
        assertThat(rejected.isFinished()).isTrue();
    }

    @Test
    void nodeExceptionMarksRunFailedAndStopsExecution() {
        List<String> executed = new ArrayList<>();
        registry.register(new WorkflowDefinition("failing", List.of(
                new FunctionalNode("ok", "LLM", ctx -> {
                    executed.add("ok");
                    return NodeResult.proceed(llmAttrs("m", 10, 5));
                }),
                new FunctionalNode("broken", "TOOL", ctx -> {
                    executed.add("broken");
                    throw new IllegalStateException("boom");
                }),
                new FunctionalNode("after", "TOOL", ctx -> {
                    executed.add("after");
                    return NodeResult.proceed();
                }))));

        WorkflowRun run = runtime.start("failing", Map.of());

        assertThat(run.status()).isEqualTo(WorkflowRunStatus.FAILED);
        assertThat(executed).containsExactly("ok", "broken");
        assertThat(run.errorMessage()).contains("broken").contains("boom");
        assertThat(run.spans()).extracting(TraceSpan::nodeId, TraceSpan::status)
                .containsExactly(tuple("ok", SpanStatus.OK), tuple("broken", SpanStatus.FAILED));
        assertThat(run.spans().get(1).error()).contains("boom");
        assertThat(run.totalInputTokens()).isEqualTo(10);
        assertThat(ledger.entries()).hasSize(1);
    }

    @Test
    void nodeFailResultMarksRunFailed() {
        registry.register(new WorkflowDefinition("guard-fail", List.of(
                new FunctionalNode("guard", "GUARD", ctx -> NodeResult.fail("命中人数为 0，无法提交")),
                new FunctionalNode("never", "TOOL", ctx -> NodeResult.proceed()))));

        WorkflowRun run = runtime.start("guard-fail", Map.of());

        assertThat(run.status()).isEqualTo(WorkflowRunStatus.FAILED);
        assertThat(run.errorMessage()).isEqualTo("命中人数为 0，无法提交");
        assertThat(run.spans()).hasSize(1);
        assertThat(run.spans().get(0).status()).isEqualTo(SpanStatus.FAILED);
        assertThat(run.spans().get(0).error()).isEqualTo("命中人数为 0，无法提交");
    }

    @Test
    void approvingOrRejectingNonWaitingRunIsRejected() {
        registry.register(new WorkflowDefinition("simple", List.of(
                new FunctionalNode("only", "GUARD", ctx -> NodeResult.proceed()))));
        WorkflowRun completed = runtime.start("simple", Map.of());

        assertThatThrownBy(() -> runtime.approve(completed.runId(), "a", "ok"))
                .isInstanceOf(InvalidRunStateException.class)
                .hasMessageContaining("COMPLETED");
        assertThatThrownBy(() -> runtime.reject(completed.runId(), "a", "no"))
                .isInstanceOf(InvalidRunStateException.class);
    }

    @Test
    void doubleDecisionIsRejected() {
        List<String> executed = new ArrayList<>();
        registry.register(approvalWorkflow(executed));
        WorkflowRun waiting = runtime.start("approval-demo", Map.of());
        runtime.reject(waiting.runId(), "bob", "预算过高");

        assertThatThrownBy(() -> runtime.approve(waiting.runId(), "alice", "late"))
                .isInstanceOf(InvalidRunStateException.class)
                .hasMessageContaining("REJECTED");
    }

    @Test
    void unknownRunAndWorkflowThrowNotFoundExceptions() {
        assertThatThrownBy(() -> runtime.approve("run-missing", "a", "ok"))
                .isInstanceOf(RunNotFoundException.class)
                .hasMessageContaining("run-missing");
        assertThatThrownBy(() -> runtime.requireRun("run-missing"))
                .isInstanceOf(RunNotFoundException.class);
        assertThatThrownBy(() -> runtime.start("missing-workflow", Map.of()))
                .isInstanceOf(WorkflowNotFoundException.class)
                .hasMessageContaining("missing-workflow");
    }

    @Test
    void listRunsReturnsNewestFirst() {
        registry.register(new WorkflowDefinition("simple", List.of(
                new FunctionalNode("only", "GUARD", ctx -> NodeResult.proceed()))));
        WorkflowRun first = runtime.start("simple", Map.of("n", 1));
        WorkflowRun second = runtime.start("simple", Map.of("n", 2));

        List<WorkflowRun> runs = runtime.listRuns();

        assertThat(runs).extracting(WorkflowRun::runId).containsExactly(second.runId(), first.runId());
    }

    @Test
    void validatesWorkflowDefinitionAndRegistry() {
        WorkflowNode node = new FunctionalNode("dup", "GUARD", ctx -> NodeResult.proceed());

        assertThatThrownBy(() -> new WorkflowDefinition("", List.of(node))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new WorkflowDefinition("w", List.of())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new WorkflowDefinition("w", List.of(node, node)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("dup");
        assertThatThrownBy(() -> new FunctionalNode(" ", "GUARD", ctx -> NodeResult.proceed()))
                .isInstanceOf(IllegalArgumentException.class);

        registry.register(new WorkflowDefinition("w", List.of(node)));
        assertThatThrownBy(() -> registry.register(new WorkflowDefinition("w", List.of(node))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("重复注册");
    }
}
