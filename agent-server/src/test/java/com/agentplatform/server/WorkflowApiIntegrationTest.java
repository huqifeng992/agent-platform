package com.agentplatform.server;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** P2 全链路集成测试：工作流 → 工具试算 → 合规护栏 → HITL 审批 → WRITE 提交 → 审计/账本查询。 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "agent.llm.provider=fake",
        "agent.dataset-size=5000",
        "agent.max-attempts=3",
        "agent.sample-size=5"
})
class WorkflowApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private JsonNode readJson(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private JsonNode startRun(String query) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/workflows/segment-plan/runs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("query", query))))
                .andExpect(status().isOk())
                .andReturn();
        return readJson(result);
    }

    @Test
    void startWorkflowPausesForApprovalThenApproveSubmitsPlan() throws Exception {
        JsonNode waiting = startRun("近30天浏览过母婴、还没下单的上海女性，排除近7天领过券的");

        assertThat(waiting.path("status").asText()).isEqualTo("WAITING_APPROVAL");
        String runId = waiting.path("runId").asText();
        assertThat(runId).startsWith("run-");
        assertThat(waiting.path("query").asText()).contains("母婴");
        assertThat(waiting.path("spans")).hasSize(4);
        assertThat(waiting.path("spans").get(0).path("nodeId").asText()).isEqualTo("generate_dsl");
        assertThat(waiting.path("spans").get(0).path("nodeType").asText()).isEqualTo("LLM");
        assertThat(waiting.path("spans").get(0).path("attributes").path("attempts").asInt()).isEqualTo(2);
        assertThat(waiting.path("spans").get(0).path("attributes").path("selfRepaired").asBoolean()).isTrue();
        assertThat(waiting.path("spans").get(1).path("nodeId").asText()).isEqualTo("estimate_segment");
        int reachCount = waiting.path("spans").get(1).path("attributes").path("reachCount").asInt();
        assertThat(reachCount).isPositive();
        assertThat(waiting.path("spans").get(2).path("nodeId").asText()).isEqualTo("guard_check");
        assertThat(waiting.path("spans").get(2).path("attributes").path("passed").asBoolean()).isTrue();
        assertThat(waiting.path("spans").get(3).path("status").asText()).isEqualTo("WAITING");
        assertThat(waiting.path("pendingApproval").path("title").asText()).isEqualTo("提交营销圈选方案审批");
        assertThat(waiting.path("pendingApproval").path("details").path("reachCount").asInt()).isEqualTo(reachCount);
        assertThat(waiting.path("pendingApproval").path("details").path("estimatedCost").asDouble())
                .isEqualTo(reachCount * 0.5);
        assertThat(waiting.path("context").path("dsl").path("version").asText()).isEqualTo("1.0");
        assertThat(waiting.path("totalInputTokens").asInt()).isPositive();

        MvcResult approveResult = mockMvc.perform(post("/api/runs/" + runId + "/approve")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"actor\":\"运营小李\",\"comment\":\"同意投放\"}"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode approved = readJson(approveResult);

        assertThat(approved.path("status").asText()).isEqualTo("COMPLETED");
        assertThat(approved.path("spans")).hasSize(6);
        JsonNode humanSpan = approved.path("spans").get(4);
        assertThat(humanSpan.path("nodeId").asText()).isEqualTo("request_approval");
        assertThat(humanSpan.path("nodeType").asText()).isEqualTo("HUMAN");
        assertThat(humanSpan.path("attributes").path("approved").asBoolean()).isTrue();
        assertThat(humanSpan.path("attributes").path("actor").asText()).isEqualTo("运营小李");
        assertThat(humanSpan.path("attributes").path("comment").asText()).isEqualTo("同意投放");
        JsonNode submitSpan = approved.path("spans").get(5);
        assertThat(submitSpan.path("nodeId").asText()).isEqualTo("submit_plan");
        assertThat(submitSpan.path("attributes").path("tool").asText()).isEqualTo("submit_segment_plan");
        assertThat(submitSpan.path("attributes").path("access").asText()).isEqualTo("WRITE");
        assertThat(submitSpan.path("attributes").path("approvedBy").asText()).isEqualTo("运营小李");
        String planId = submitSpan.path("attributes").path("planId").asText();
        assertThat(planId).startsWith("PLAN-");
        assertThat(approved.path("context").path("plan").path("planId").asText()).isEqualTo(planId);
        assertThat(approved.path("pendingApproval").isNull()).isTrue();

        mockMvc.perform(get("/api/runs/" + runId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.spans.length()").value(6));

        JsonNode audit = readJson(mockMvc.perform(get("/api/audit/tools").param("runId", runId))
                .andExpect(status().isOk()).andReturn());
        assertThat(audit).hasSize(2);
        assertThat(audit.get(0).path("toolName").asText()).isEqualTo("estimate_segment");
        assertThat(audit.get(0).path("access").asText()).isEqualTo("DRY_RUN");
        assertThat(audit.get(0).path("actor").asText()).isEqualTo("system:agent");
        assertThat(audit.get(1).path("toolName").asText()).isEqualTo("submit_segment_plan");
        assertThat(audit.get(1).path("access").asText()).isEqualTo("WRITE");
        assertThat(audit.get(1).path("actor").asText()).isEqualTo("human:运营小李");
        assertThat(audit.get(1).path("success").asBoolean()).isTrue();

        mockMvc.perform(get("/api/ledger"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.totalCalls").isNumber())
                .andExpect(jsonPath("$.byModel['demo-scripted'].totalCalls").isNumber());

        JsonNode plans = readJson(mockMvc.perform(get("/api/plans")).andExpect(status().isOk()).andReturn());
        boolean planFound = false;
        for (JsonNode plan : plans) {
            if (planId.equals(plan.path("planId").asText())) {
                planFound = true;
                assertThat(plan.path("submittedBy").asText()).isEqualTo("运营小李");
                assertThat(plan.path("reachCount").asInt()).isEqualTo(reachCount);
                assertThat(plan.path("status").asText()).isEqualTo("SUBMITTED");
                assertThat(plan.path("runId").asText()).isEqualTo(runId);
            }
        }
        assertThat(planFound).isTrue();
    }

    @Test
    void rejectEndsWorkflowWithoutCreatingPlan() throws Exception {
        JsonNode waiting = startRun("积分超过3万、安装了 App 且未退订营销的用户");
        String runId = waiting.path("runId").asText();
        assertThat(waiting.path("status").asText()).isEqualTo("WAITING_APPROVAL");
        assertThat(waiting.path("spans")).hasSize(4);

        MvcResult rejectResult = mockMvc.perform(post("/api/runs/" + runId + "/reject")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"actor\":\"审批人老李\",\"comment\":\"预算需要再评估\"}"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode rejected = readJson(rejectResult);

        assertThat(rejected.path("status").asText()).isEqualTo("REJECTED");
        assertThat(rejected.path("spans")).hasSize(5);
        assertThat(rejected.path("spans").get(4).path("nodeType").asText()).isEqualTo("HUMAN");
        assertThat(rejected.path("spans").get(4).path("attributes").path("approved").asBoolean()).isFalse();
        assertThat(rejected.path("spans").get(4).path("attributes").path("actor").asText()).isEqualTo("审批人老李");
        assertThat(rejected.path("errorMessage").asText()).contains("审批被拒绝").contains("预算需要再评估");
        assertThat(rejected.path("context").has("plan")).isFalse();

        JsonNode audit = readJson(mockMvc.perform(get("/api/audit/tools").param("runId", runId))
                .andExpect(status().isOk()).andReturn());
        assertThat(audit).hasSize(1);
        assertThat(audit.get(0).path("toolName").asText()).isEqualTo("estimate_segment");
    }

    @Test
    void approvingCompletedRunReturns409() throws Exception {
        String runId = startRun("上海女性用户").path("runId").asText();
        mockMvc.perform(post("/api/runs/" + runId + "/approve")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/runs/" + runId + "/approve")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value(org.hamcrest.Matchers.containsString("不能执行审批操作")));
    }

    @Test
    void unknownRunReturns404() throws Exception {
        mockMvc.perform(post("/api/runs/run-missing/approve")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value(org.hamcrest.Matchers.containsString("运行不存在")));
        mockMvc.perform(get("/api/runs/run-missing"))
                .andExpect(status().isNotFound());
    }

    @Test
    void blankQueryReturns400() throws Exception {
        mockMvc.perform(post("/api/workflows/segment-plan/runs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"query\":\"  \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("query 不能为空"));
    }

    @Test
    void listsRecentRunsWithLatestFirst() throws Exception {
        JsonNode first = startRun("上海女性用户");
        JsonNode second = startRun("上海女性用户");

        JsonNode runs = readJson(mockMvc.perform(get("/api/runs")).andExpect(status().isOk()).andReturn());

        assertThat(runs.isArray()).isTrue();
        assertThat(runs.size()).isGreaterThanOrEqualTo(2);
        assertThat(runs.get(0).path("runId").asText()).isEqualTo(second.path("runId").asText());
        assertThat(runs.get(0).path("status").asText()).isEqualTo("WAITING_APPROVAL");
        assertThat(runs.get(0).path("query").asText()).isEqualTo("上海女性用户");
        assertThat(runs.get(1).path("runId").asText()).isEqualTo(first.path("runId").asText());
    }
}
