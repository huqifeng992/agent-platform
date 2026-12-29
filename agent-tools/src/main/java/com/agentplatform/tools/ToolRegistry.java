package com.agentplatform.tools;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 工具注册中心：统一管理工具定义、入参 Schema 校验、调用执行与审计记录。
 *
 * <p>设计要点：
 * <ul>
 *   <li>读写分级：READ / DRY_RUN / WRITE，WRITE 工具声明 requiresApproval，由工作流审批节点把关；</li>
 *   <li>每次调用都会记录审计条目（工具、级别、主体、耗时、成功与否）；</li>
 *   <li>工具内部异常被转换为 {@link ToolResult#error(String)} 并如实记录审计，不向上抛出；</li>
 *   <li>入参缺失必填字段时在调用前拒绝（{@link ToolInputException}）。</li>
 * </ul>
 */
public final class ToolRegistry {

    private record RegisteredTool(ToolDefinition definition, ToolHandler handler) {
    }

    private final Map<String, RegisteredTool> tools = new ConcurrentHashMap<>();
    private final List<String> registrationOrder = new CopyOnWriteArrayList<>();
    private final List<ToolAuditEntry> auditLog = new CopyOnWriteArrayList<>();
    private final AtomicLong auditSeq = new AtomicLong();

    /**
     * 注册工具；同名工具重复注册将被拒绝。
     */
    public void register(ToolDefinition definition, ToolHandler handler) {
        Objects.requireNonNull(definition, "definition");
        Objects.requireNonNull(handler, "handler");
        RegisteredTool existing = tools.putIfAbsent(definition.name(), new RegisteredTool(definition, handler));
        if (existing != null) {
            throw new IllegalArgumentException("工具重复注册: " + definition.name());
        }
        registrationOrder.add(definition.name());
    }

    public List<ToolDefinition> definitions() {
        return registrationOrder.stream()
                .map(name -> tools.get(name).definition())
                .toList();
    }

    public Optional<ToolDefinition> definition(String name) {
        RegisteredTool tool = name == null ? null : tools.get(name);
        return tool == null ? Optional.empty() : Optional.of(tool.definition());
    }

    public List<ToolAuditEntry> auditLog() {
        return List.copyOf(auditLog);
    }

    public List<ToolAuditEntry> auditLogByRun(String runId) {
        return auditLog.stream().filter(e -> Objects.equals(runId, e.runId())).toList();
    }

    /**
     * 调用工具。未注册抛出 {@link ToolNotFoundException}；缺少必填参数抛出 {@link ToolInputException}。
     * 工具执行结果（包括业务失败或异常）统一包装为 {@link ToolResult} 并写入审计日志。
     */
    public ToolResult invoke(String name, Map<String, Object> input, ToolInvocationContext context) {
        RegisteredTool tool = name == null ? null : tools.get(name);
        if (tool == null) {
            throw new ToolNotFoundException("工具不存在: " + name);
        }
        Map<String, Object> safeInput = input == null ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(input));
        validateRequired(tool.definition(), safeInput);

        ToolInvocationContext ctx = context == null ? new ToolInvocationContext(null, "unknown") : context;
        long startNanos = System.nanoTime();
        ToolResult result;
        try {
            result = tool.handler().handle(safeInput);
            if (result == null) {
                result = ToolResult.error("工具 " + name + " 返回空结果");
            }
        } catch (RuntimeException e) {
            result = ToolResult.error("工具执行异常: " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
        }
        long latencyMs = (System.nanoTime() - startNanos) / 1_000_000;
        auditLog.add(new ToolAuditEntry(
                auditSeq.incrementAndGet(),
                name,
                tool.definition().access(),
                ctx.runId(),
                ctx.actor(),
                result.success(),
                latencyMs,
                System.currentTimeMillis(),
                result.error()));
        return result;
    }

    @SuppressWarnings("unchecked")
    private static void validateRequired(ToolDefinition definition, Map<String, Object> input) {
        Object required = definition.inputSchema().get("required");
        if (!(required instanceof Collection<?> requiredFields)) {
            return;
        }
        for (Object field : requiredFields) {
            String key = String.valueOf(field);
            Object value = input.get(key);
            if (value == null || (value instanceof String s && s.isBlank())) {
                throw new ToolInputException("工具 " + definition.name() + " 缺少必填参数: " + key);
            }
        }
    }
}
