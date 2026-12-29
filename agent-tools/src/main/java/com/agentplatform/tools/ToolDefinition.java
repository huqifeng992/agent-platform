package com.agentplatform.tools;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * 工具元数据定义。
 *
 * @param name             工具名（唯一）
 * @param description      工具说明，供模型/调用方理解
 * @param access           访问级别
 * @param requiresApproval 执行前是否需要人工审批（WRITE 工具应为 true）
 * @param inputSchema      JSON Schema 形式的入参定义（至少包含 type=object 与 required 列表）
 */
public record ToolDefinition(
        String name,
        String description,
        ToolAccess access,
        boolean requiresApproval,
        Map<String, Object> inputSchema
) {
    public ToolDefinition {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("工具名不能为空");
        }
        Objects.requireNonNull(access, "access");
        inputSchema = inputSchema == null ? Map.of("type", "object", "properties", Map.of())
                : Collections.unmodifiableMap(new LinkedHashMap<>(inputSchema));
    }
}
