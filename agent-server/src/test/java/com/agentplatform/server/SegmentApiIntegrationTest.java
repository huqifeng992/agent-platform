package com.agentplatform.server;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 全链路集成测试：HTTP API → SegmentAgent → DemoModelGateway 自修复 → 校验 → 试算。 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "agent.llm.provider=fake",
        "agent.dataset-size=5000",
        "agent.max-attempts=3",
        "agent.sample-size=5"
})
class SegmentApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void generatesSegmentWithRepairLoop() throws Exception {
        mockMvc.perform(post("/api/segment/generate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"query\":\"近30天浏览过母婴、还没下单的上海女性，排除近7天领过券的\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.modelName").value("demo-scripted"))
                .andExpect(jsonPath("$.failureReason").value("NONE"))
                .andExpect(jsonPath("$.attempts.length()").value(2))
                .andExpect(jsonPath("$.attempts[0].valid").value(false))
                .andExpect(jsonPath("$.attempts[0].validationErrors[0].code").value("VALUE_NOT_ALLOWED"))
                .andExpect(jsonPath("$.attempts[0].validationErrors[0].path").value("conditions[0].value"))
                .andExpect(jsonPath("$.attempts[1].valid").value(true))
                .andExpect(jsonPath("$.dsl.version").value("1.0"))
                .andExpect(jsonPath("$.dsl.logic").value("AND"))
                .andExpect(jsonPath("$.dsl.conditions.length()").value(5))
                .andExpect(jsonPath("$.dsl.conditions[0].value").value("F"))
                .andExpect(jsonPath("$.dsl.maxReach").value(100000))
                .andExpect(jsonPath("$.estimate.totalUsers").value(5000))
                .andExpect(jsonPath("$.estimate.matchedCount").isNumber())
                .andExpect(jsonPath("$.estimate.capped").value(false))
                .andExpect(jsonPath("$.estimate.sample.length()").value(5))
                .andExpect(jsonPath("$.estimate.sample[0].gender").value("F"))
                .andExpect(jsonPath("$.estimate.sample[0].city").value("上海"))
                .andExpect(jsonPath("$.totalInputTokens").isNumber())
                .andExpect(jsonPath("$.totalOutputTokens").isNumber());
    }

    @Test
    void returnsCappedEstimateForMemberSegment() throws Exception {
        mockMvc.perform(post("/api/segment/generate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"query\":\"非退订的银卡及以上女性会员，触达上限500\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.attempts.length()").value(1))
                .andExpect(jsonPath("$.estimate.capped").value(true))
                .andExpect(jsonPath("$.estimate.reachCount").value(500))
                .andExpect(jsonPath("$.estimate.matchedCount").isNumber());
    }

    @Test
    void rejectsBlankQueryWith400() throws Exception {
        mockMvc.perform(post("/api/segment/generate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"query\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("query 不能为空"));
    }

    @Test
    void rejectsMalformedJsonWith400() throws Exception {
        mockMvc.perform(post("/api/segment/generate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{oops"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("请求体不是合法 JSON"));
    }

    @Test
    void exposesTagCatalog() throws Exception {
        mockMvc.perform(get("/api/tags"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(14))
                .andExpect(jsonPath("$[0].name").value("user.gender"))
                .andExpect(jsonPath("$[13].name").value("risk.blacklist"))
                .andExpect(jsonPath("$[13].queryable").value(false));
    }

    @Test
    void exposesMeta() throws Exception {
        mockMvc.perform(get("/api/meta"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.modelName").value("demo-scripted"))
                .andExpect(jsonPath("$.provider").value("fake"))
                .andExpect(jsonPath("$.datasetSize").value(5000))
                .andExpect(jsonPath("$.maxAttempts").value(3));
    }
}
