package com.agentplatform.core.workflow;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** 工作流定义注册表。 */
public final class WorkflowRegistry {

    private final Map<String, WorkflowDefinition> definitions = new ConcurrentHashMap<>();

    public void register(WorkflowDefinition definition) {
        if (definition == null) {
            throw new IllegalArgumentException("工作流定义不能为空");
        }
        WorkflowDefinition existing = definitions.putIfAbsent(definition.name(), definition);
        if (existing != null) {
            throw new IllegalArgumentException("工作流重复注册: " + definition.name());
        }
    }

    public WorkflowDefinition require(String name) {
        WorkflowDefinition definition = name == null ? null : definitions.get(name);
        if (definition == null) {
            throw new WorkflowNotFoundException("工作流不存在: " + name);
        }
        return definition;
    }

    public Optional<WorkflowDefinition> find(String name) {
        return name == null ? Optional.empty() : Optional.ofNullable(definitions.get(name));
    }
}
