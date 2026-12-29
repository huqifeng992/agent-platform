package com.agentplatform.core.workflow;

/** 工作流节点：读取/修改上下文并返回节点结果。实现类应无状态且线程安全。 */
public interface WorkflowNode {

    /** 节点唯一 ID。 */
    String id();

    /** 节点类型：LLM / TOOL / GUARD / APPROVAL / ... */
    String type();

    NodeResult execute(WorkflowContext context);
}
