package com.agentplatform.core.workflow;

import java.util.List;
import java.util.Optional;

/** 工作流运行记录存储抽象（P2 为进程内实现，后续可替换为数据库）。 */
public interface RunStore {

    void save(WorkflowRun run);

    Optional<WorkflowRun> find(String runId);

    /** 最近的运行在前。 */
    List<WorkflowRun> findAll();
}
