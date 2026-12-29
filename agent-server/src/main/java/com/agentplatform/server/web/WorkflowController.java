package com.agentplatform.server.web;

import com.agentplatform.app.segment.workflow.SegmentPlan;
import com.agentplatform.app.segment.workflow.SegmentPlanRepository;
import com.agentplatform.app.segment.workflow.SegmentPlanWorkflowFactory;
import com.agentplatform.core.workflow.WorkflowRun;
import com.agentplatform.core.workflow.WorkflowRuntime;
import com.agentplatform.observe.TokenLedger;
import com.agentplatform.tools.ToolAuditEntry;
import com.agentplatform.tools.ToolRegistry;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** P2 工作流与平台可观测 API：运行、HITL 审批、工具审计、Token 账本、方案列表。 */
@RestController
@RequestMapping("/api")
public class WorkflowController {

    private final WorkflowRuntime workflowRuntime;
    private final ToolRegistry toolRegistry;
    private final TokenLedger tokenLedger;
    private final SegmentPlanRepository planRepository;

    public WorkflowController(WorkflowRuntime workflowRuntime, ToolRegistry toolRegistry,
                              TokenLedger tokenLedger, SegmentPlanRepository planRepository) {
        this.workflowRuntime = workflowRuntime;
        this.toolRegistry = toolRegistry;
        this.tokenLedger = tokenLedger;
        this.planRepository = planRepository;
    }

    @PostMapping("/workflows/segment-plan/runs")
    public WorkflowRunView start(@RequestBody(required = false) StartRunRequest request) {
        if (request == null || request.query() == null || request.query().isBlank()) {
            throw new IllegalArgumentException("query 不能为空");
        }
        WorkflowRun run = workflowRuntime.start(SegmentPlanWorkflowFactory.WORKFLOW_NAME,
                Map.of(SegmentPlanWorkflowFactory.KEY_QUERY, request.query().trim()));
        return WorkflowRunView.from(run);
    }

    @GetMapping("/runs")
    public List<RunSummaryView> listRuns() {
        return workflowRuntime.listRuns().stream().map(RunSummaryView::from).toList();
    }

    @GetMapping("/runs/{runId}")
    public WorkflowRunView getRun(@PathVariable String runId) {
        return WorkflowRunView.from(workflowRuntime.requireRun(runId));
    }

    @PostMapping("/runs/{runId}/approve")
    public WorkflowRunView approve(@PathVariable String runId,
                                   @RequestBody(required = false) ApprovalRequest request) {
        ApprovalRequest req = request == null ? new ApprovalRequest(null, null) : request;
        return WorkflowRunView.from(workflowRuntime.approve(runId, req.actor(), req.comment()));
    }

    @PostMapping("/runs/{runId}/reject")
    public WorkflowRunView reject(@PathVariable String runId,
                                  @RequestBody(required = false) ApprovalRequest request) {
        ApprovalRequest req = request == null ? new ApprovalRequest(null, null) : request;
        return WorkflowRunView.from(workflowRuntime.reject(runId, req.actor(), req.comment()));
    }

    @GetMapping("/audit/tools")
    public List<ToolAuditEntry> toolAudit(@RequestParam(required = false) String runId) {
        return runId == null || runId.isBlank() ? toolRegistry.auditLog() : toolRegistry.auditLogByRun(runId);
    }

    @GetMapping("/ledger")
    public LedgerView ledger() {
        return new LedgerView(tokenLedger.summary(), tokenLedger.summaryByModel(), tokenLedger.entries());
    }

    @GetMapping("/plans")
    public List<SegmentPlan> plans() {
        return planRepository.findAll();
    }
}
