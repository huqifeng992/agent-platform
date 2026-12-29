package com.agentplatform.core.workflow;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/** 进程内运行记录存储：按运行首次保存顺序倒序返回。 */
public final class InMemoryRunStore implements RunStore {

    private final Map<String, WorkflowRun> runs = new ConcurrentHashMap<>();
    private final List<String> order = new CopyOnWriteArrayList<>();

    @Override
    public void save(WorkflowRun run) {
        String runId = run.runId();
        boolean isNew = runs.put(runId, run) == null;
        if (isNew) {
            order.add(runId);
        }
    }

    @Override
    public Optional<WorkflowRun> find(String runId) {
        return runId == null ? Optional.empty() : Optional.ofNullable(runs.get(runId));
    }

    @Override
    public List<WorkflowRun> findAll() {
        List<WorkflowRun> result = new ArrayList<>(order.size());
        for (int i = order.size() - 1; i >= 0; i--) {
            WorkflowRun run = runs.get(order.get(i));
            if (run != null) {
                result.add(run);
            }
        }
        return result;
    }
}
