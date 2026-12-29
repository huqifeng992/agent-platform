package com.agentplatform.tools;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ToolRegistryTest {

    private static final Map<String, Object> SCHEMA_SEARCH = Map.of(
            "type", "object",
            "properties", Map.of("keyword", Map.of("type", "string")),
            "required", List.of("keyword"));

    private static ToolDefinition def(String name, ToolAccess access, boolean approval, Map<String, Object> schema) {
        return new ToolDefinition(name, "desc of " + name, access, approval, schema);
    }

    @Test
    void registersAndListsDefinitionsInOrder() {
        ToolRegistry registry = new ToolRegistry();
        registry.register(def("list_tags", ToolAccess.READ, false, Map.of()), input -> ToolResult.ok("tags", Map.of()));
        registry.register(def("submit_plan", ToolAccess.WRITE, true, Map.of("type", "object", "properties", Map.of())),
                input -> ToolResult.ok("submitted", Map.of("planId", "PLAN-1")));

        assertThat(registry.definitions()).extracting(ToolDefinition::name)
                .containsExactly("list_tags", "submit_plan");
        assertThat(registry.definition("submit_plan")).get()
                .extracting(ToolDefinition::access, ToolDefinition::requiresApproval)
                .containsExactly(ToolAccess.WRITE, true);
        assertThat(registry.definition("missing")).isEmpty();
    }

    @Test
    void rejectsDuplicateRegistration() {
        ToolRegistry registry = new ToolRegistry();
        registry.register(def("t", ToolAccess.READ, false, Map.of()), input -> ToolResult.ok("ok", Map.of()));

        assertThatThrownBy(() -> registry.register(def("t", ToolAccess.READ, false, Map.of()), input -> ToolResult.ok("ok", Map.of())))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("重复注册");
    }

    @Test
    void invokesToolAndRecordsAuditEntry() {
        ToolRegistry registry = new ToolRegistry();
        registry.register(def("search", ToolAccess.READ, false, SCHEMA_SEARCH),
                input -> ToolResult.ok("found", Map.of("keyword", input.get("keyword"))));

        ToolResult result = registry.invoke("search", Map.of("keyword", "母婴"), new ToolInvocationContext("run-1", "system:agent"));

        assertThat(result.success()).isTrue();
        assertThat(result.data()).containsEntry("keyword", "母婴");
        List<ToolAuditEntry> audit = registry.auditLog();
        assertThat(audit).hasSize(1);
        ToolAuditEntry entry = audit.get(0);
        assertThat(entry.seq()).isEqualTo(1);
        assertThat(entry.toolName()).isEqualTo("search");
        assertThat(entry.access()).isEqualTo(ToolAccess.READ);
        assertThat(entry.runId()).isEqualTo("run-1");
        assertThat(entry.actor()).isEqualTo("system:agent");
        assertThat(entry.success()).isTrue();
        assertThat(entry.error()).isNull();
        assertThat(entry.latencyMs()).isGreaterThanOrEqualTo(0);
        assertThat(registry.auditLogByRun("run-1")).hasSize(1);
        assertThat(registry.auditLogByRun("run-2")).isEmpty();
    }

    @Test
    void rejectsMissingRequiredInputBeforeInvocation() {
        ToolRegistry registry = new ToolRegistry();
        registry.register(def("search", ToolAccess.READ, false, SCHEMA_SEARCH),
                input -> ToolResult.ok("found", Map.of()));

        assertThatThrownBy(() -> registry.invoke("search", Map.of(), new ToolInvocationContext("run-1", "a")))
                .isInstanceOf(ToolInputException.class)
                .hasMessageContaining("keyword");
        assertThatThrownBy(() -> registry.invoke("search", Map.of("keyword", "  "), new ToolInvocationContext("run-1", "a")))
                .isInstanceOf(ToolInputException.class);
        assertThat(registry.auditLog()).isEmpty();
    }

    @Test
    void rejectsUnknownTool() {
        ToolRegistry registry = new ToolRegistry();

        assertThatThrownBy(() -> registry.invoke("nope", Map.of(), new ToolInvocationContext("r", "a")))
                .isInstanceOf(ToolNotFoundException.class)
                .hasMessageContaining("nope");
    }

    @Test
    void convertsHandlerExceptionToErrorResultAndAuditsFailure() {
        ToolRegistry registry = new ToolRegistry();
        registry.register(def("boom", ToolAccess.DRY_RUN, false, Map.of()), input -> {
            throw new IllegalStateException("handler exploded");
        });

        ToolResult result = registry.invoke("boom", null, null);

        assertThat(result.success()).isFalse();
        assertThat(result.error()).contains("handler exploded");
        ToolAuditEntry entry = registry.auditLog().get(0);
        assertThat(entry.success()).isFalse();
        assertThat(entry.error()).contains("handler exploded");
        assertThat(entry.actor()).isEqualTo("unknown");
    }

    @Test
    void convertsNullHandlerResultToErrorResult() {
        ToolRegistry registry = new ToolRegistry();
        registry.register(def("nullTool", ToolAccess.READ, false, Map.of()), input -> null);

        ToolResult result = registry.invoke("nullTool", Map.of(), new ToolInvocationContext("r", "a"));

        assertThat(result.success()).isFalse();
        assertThat(result.error()).contains("返回空结果");
    }

    @Test
    void businessFailureResultIsPreserved() {
        ToolRegistry registry = new ToolRegistry();
        registry.register(def("validator", ToolAccess.READ, false, Map.of()), input -> ToolResult.error("校验失败: 3 个错误"));

        ToolResult result = registry.invoke("validator", Map.of(), new ToolInvocationContext("r", "a"));

        assertThat(result.success()).isFalse();
        assertThat(result.error()).isEqualTo("校验失败: 3 个错误");
        assertThat(registry.auditLog()).extracting(ToolAuditEntry::success).containsExactly(false);
    }

    @Test
    void inputMapIsDefensiveCopy() {
        ToolRegistry registry = new ToolRegistry();
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("k", "v1");
        Map<String, Object> seen = new LinkedHashMap<>();
        registry.register(def("capture", ToolAccess.READ, false, Map.of()), args -> {
            seen.putAll(args);
            return ToolResult.ok("ok", Map.of());
        });

        registry.invoke("capture", input, new ToolInvocationContext("r", "a"));
        input.put("k", "v2");

        assertThat(seen).containsEntry("k", "v1");
    }
}
