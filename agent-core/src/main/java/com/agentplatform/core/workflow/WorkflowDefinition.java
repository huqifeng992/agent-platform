package com.agentplatform.core.workflow;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * 工作流定义：有序节点列表，按顺序执行；遇到 WAIT_APPROVAL 暂停，审批通过后从下一个节点继续。
 */
public final class WorkflowDefinition {

    private final String name;
    private final List<WorkflowNode> nodes;
    private final Map<String, Integer> indexById;

    public WorkflowDefinition(String name, List<WorkflowNode> nodes) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("工作流名称不能为空");
        }
        Objects.requireNonNull(nodes, "nodes");
        if (nodes.isEmpty()) {
            throw new IllegalArgumentException("工作流至少需要一个节点");
        }
        Map<String, Integer> index = new HashMap<>();
        List<WorkflowNode> copy = new ArrayList<>(nodes.size());
        for (int i = 0; i < nodes.size(); i++) {
            WorkflowNode node = Objects.requireNonNull(nodes.get(i), "node");
            if (index.putIfAbsent(node.id(), i) != null) {
                throw new IllegalArgumentException("节点 ID 重复: " + node.id());
            }
            copy.add(node);
        }
        this.name = name;
        this.nodes = List.copyOf(copy);
        this.indexById = Map.copyOf(index);
    }

    public String name() {
        return name;
    }

    public List<WorkflowNode> nodes() {
        return nodes;
    }

    public WorkflowNode nodeAt(int index) {
        return nodes.get(index);
    }

    public int size() {
        return nodes.size();
    }

    public Optional<WorkflowNode> node(String nodeId) {
        Integer index = nodeId == null ? null : indexById.get(nodeId);
        return index == null ? Optional.empty() : Optional.of(nodes.get(index));
    }

    public int indexOf(String nodeId) {
        Integer index = nodeId == null ? null : indexById.get(nodeId);
        if (index == null) {
            throw new WorkflowException("工作流 " + name + " 中不存在节点: " + nodeId);
        }
        return index;
    }
}
