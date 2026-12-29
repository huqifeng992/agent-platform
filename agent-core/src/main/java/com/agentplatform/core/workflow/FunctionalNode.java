package com.agentplatform.core.workflow;

import java.util.Objects;
import java.util.function.Function;

/** 函数式节点：便于用 lambda 定义编排逻辑。 */
public final class FunctionalNode implements WorkflowNode {

    private final String id;
    private final String type;
    private final Function<WorkflowContext, NodeResult> action;

    public FunctionalNode(String id, String type, Function<WorkflowContext, NodeResult> action) {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("节点 ID 不能为空");
        }
        this.id = id;
        this.type = Objects.requireNonNull(type, "type");
        this.action = Objects.requireNonNull(action, "action");
    }

    @Override
    public String id() {
        return id;
    }

    @Override
    public String type() {
        return type;
    }

    @Override
    public NodeResult execute(WorkflowContext context) {
        return action.apply(context);
    }
}
