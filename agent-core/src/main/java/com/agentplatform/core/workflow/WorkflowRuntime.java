package com.agentplatform.core.workflow;

import com.agentplatform.observe.SpanStatus;
import com.agentplatform.observe.TokenLedger;
import com.agentplatform.observe.TokenUsageEntry;
import com.agentplatform.observe.TraceSpan;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * 工作流运行时：顺序执行节点、记录 Trace Span 与 Token 账本，并支持 HITL 审批暂停/恢复。
 *
 * <p>状态机：
 * <pre>
 * RUNNING --WAIT_APPROVAL--> WAITING_APPROVAL --approve--> RUNNING --> COMPLETED
 *                                              --reject---> REJECTED
 * RUNNING --fail/exception--> FAILED
 * </pre>
 *
 * <p>Token 统计约定：节点在 {@link NodeResult#attributes()} 中提供 {@code model}、
 * {@code inputTokens}、{@code outputTokens}，运行时负责累计到运行记录并写入 {@link TokenLedger}。
 */
public final class WorkflowRuntime {

    private static final String ATTR_MODEL = "model";
    private static final String ATTR_INPUT_TOKENS = "inputTokens";
    private static final String ATTR_OUTPUT_TOKENS = "outputTokens";

    private final WorkflowRegistry registry;
    private final RunStore runStore;
    private final TokenLedger tokenLedger;

    public WorkflowRuntime(WorkflowRegistry registry, RunStore runStore, TokenLedger tokenLedger) {
        this.registry = Objects.requireNonNull(registry, "registry");
        this.runStore = Objects.requireNonNull(runStore, "runStore");
        this.tokenLedger = Objects.requireNonNull(tokenLedger, "tokenLedger");
    }

    /** 启动一次工作流运行并执行到结束、失败或等待审批。 */
    public WorkflowRun start(String workflowName, Map<String, Object> initialContext) {
        WorkflowDefinition definition = registry.require(workflowName);
        String runId = "run-" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        WorkflowContext context = new WorkflowContext(runId, initialContext);
        long now = System.currentTimeMillis();
        WorkflowRun run = new WorkflowRun(runId, workflowName, WorkflowRunStatus.RUNNING,
                context.snapshot(), List.of(), null, null, null, 0, 0, now, now);
        runStore.save(run);
        return executeFrom(definition, run, context, 0);
    }

    /** 审批通过：记录人工决策并从审批节点的下一个节点继续执行。 */
    public WorkflowRun approve(String runId, String actor, String comment) {
        return decide(runId, true, actor, comment);
    }

    /** 审批拒绝：记录人工决策，运行进入 REJECTED，后续节点不再执行。 */
    public WorkflowRun reject(String runId, String actor, String comment) {
        return decide(runId, false, actor, comment);
    }

    public WorkflowRun requireRun(String runId) {
        return runStore.find(runId).orElseThrow(() -> new RunNotFoundException("运行不存在: " + runId));
    }

    public List<WorkflowRun> listRuns() {
        return runStore.findAll();
    }

    private WorkflowRun decide(String runId, boolean approved, String actor, String comment) {
        WorkflowRun run = requireRun(runId);
        if (run.status() != WorkflowRunStatus.WAITING_APPROVAL) {
            throw new InvalidRunStateException("运行 " + runId + " 当前状态为 " + run.status() + "，不能执行审批操作");
        }
        WorkflowDefinition definition = registry.require(run.workflowName());
        String safeActor = actor == null || actor.isBlank() ? "web-user" : actor.trim();
        String safeComment = comment == null ? "" : comment.trim();
        long now = System.currentTimeMillis();
        long waitedMs = run.pendingApproval() == null ? 0L
                : Math.max(0L, now - run.pendingApproval().requestedAt());

        WorkflowContext context = new WorkflowContext(runId, run.context());
        Map<String, Object> approvalRecord = new LinkedHashMap<>();
        approvalRecord.put("approved", approved);
        approvalRecord.put("actor", safeActor);
        approvalRecord.put("comment", safeComment);
        approvalRecord.put("decidedAt", now);
        context.put("approval", approvalRecord);

        Map<String, Object> attributes = new LinkedHashMap<>();
        attributes.put("approved", approved);
        attributes.put("actor", safeActor);
        attributes.put("comment", safeComment);
        attributes.put("waitedMs", waitedMs);

        List<TraceSpan> spans = new ArrayList<>(run.spans());
        spans.add(new TraceSpan(nextSpanId(spans), run.waitingNodeId(), "HUMAN", SpanStatus.OK,
                now, 0L, attributes, null));

        if (!approved) {
            String message = safeComment.isEmpty() ? "审批被拒绝" : "审批被拒绝: " + safeComment;
            WorkflowRun rejected = new WorkflowRun(runId, run.workflowName(), WorkflowRunStatus.REJECTED,
                    context.snapshot(), spans, null, null, message,
                    run.totalInputTokens(), run.totalOutputTokens(), run.createdAt(), now);
            runStore.save(rejected);
            return rejected;
        }

        int approvalNodeIndex = definition.indexOf(run.waitingNodeId());
        WorkflowRun running = new WorkflowRun(runId, run.workflowName(), WorkflowRunStatus.RUNNING,
                context.snapshot(), spans, null, null, null,
                run.totalInputTokens(), run.totalOutputTokens(), run.createdAt(), now);
        runStore.save(running);
        return executeFrom(definition, running, context, approvalNodeIndex + 1);
    }

    private WorkflowRun executeFrom(WorkflowDefinition definition, WorkflowRun run,
                                    WorkflowContext context, int startIndex) {
        List<TraceSpan> spans = new ArrayList<>(run.spans());
        int totalInput = run.totalInputTokens();
        int totalOutput = run.totalOutputTokens();

        for (int i = startIndex; i < definition.size(); i++) {
            WorkflowNode node = definition.nodeAt(i);
            long startedAt = System.currentTimeMillis();
            long startNanos = System.nanoTime();
            NodeResult result;
            try {
                result = node.execute(context);
                if (result == null) {
                    result = NodeResult.fail("节点 " + node.id() + " 返回空结果");
                }
            } catch (RuntimeException e) {
                String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                result = NodeResult.fail("节点 " + node.id() + " 执行异常: " + message);
            }
            long latencyMs = (System.nanoTime() - startNanos) / 1_000_000;
            long finishedAt = System.currentTimeMillis();

            TokenDelta delta = accumulateTokens(run.runId(), node.id(), result.attributes(), finishedAt);
            totalInput += delta.inputTokens();
            totalOutput += delta.outputTokens();

            switch (result.outcome()) {
                case CONTINUE -> {
                    spans.add(new TraceSpan(nextSpanId(spans), node.id(), node.type(), SpanStatus.OK,
                            startedAt, latencyMs, result.attributes(), null));
                    WorkflowRun updated = new WorkflowRun(run.runId(), run.workflowName(),
                            WorkflowRunStatus.RUNNING, context.snapshot(), spans, null, null, null,
                            totalInput, totalOutput, run.createdAt(), finishedAt);
                    runStore.save(updated);
                }
                case WAIT_APPROVAL -> {
                    spans.add(new TraceSpan(nextSpanId(spans), node.id(), node.type(), SpanStatus.WAITING,
                            startedAt, latencyMs, result.attributes(), null));
                    WorkflowRun waiting = new WorkflowRun(run.runId(), run.workflowName(),
                            WorkflowRunStatus.WAITING_APPROVAL, context.snapshot(), spans,
                            result.approval(), node.id(), null,
                            totalInput, totalOutput, run.createdAt(), finishedAt);
                    runStore.save(waiting);
                    return waiting;
                }
                case FAIL -> {
                    spans.add(new TraceSpan(nextSpanId(spans), node.id(), node.type(), SpanStatus.FAILED,
                            startedAt, latencyMs, result.attributes(), result.message()));
                    WorkflowRun failed = new WorkflowRun(run.runId(), run.workflowName(),
                            WorkflowRunStatus.FAILED, context.snapshot(), spans, null, null, result.message(),
                            totalInput, totalOutput, run.createdAt(), finishedAt);
                    runStore.save(failed);
                    return failed;
                }
            }
        }

        // 恢复执行时本地累计值需要叠加到 run 已有 totals 上（executeFrom 入参已含历史值）
        long now = System.currentTimeMillis();
        WorkflowRun completed = new WorkflowRun(run.runId(), run.workflowName(), WorkflowRunStatus.COMPLETED,
                context.snapshot(), spans, null, null, null,
                totalInput, totalOutput, run.createdAt(), now);
        runStore.save(completed);
        return completed;
    }

    private record TokenDelta(int inputTokens, int outputTokens) {
    }

    private TokenDelta accumulateTokens(String runId, String nodeId, Map<String, Object> attributes, long timestamp) {
        int input = intAttribute(attributes, ATTR_INPUT_TOKENS);
        int output = intAttribute(attributes, ATTR_OUTPUT_TOKENS);
        if (input > 0 || output > 0) {
            Object model = attributes.get(ATTR_MODEL);
            tokenLedger.record(new TokenUsageEntry(runId, nodeId,
                    model == null ? "unknown" : String.valueOf(model), input, output, timestamp));
        }
        return new TokenDelta(input, output);
    }

    private static int intAttribute(Map<String, Object> attributes, String key) {
        Object value = attributes.get(key);
        return value instanceof Number number ? Math.max(0, number.intValue()) : 0;
    }

    private static String nextSpanId(List<TraceSpan> spans) {
        return "span-" + (spans.size() + 1);
    }
}
