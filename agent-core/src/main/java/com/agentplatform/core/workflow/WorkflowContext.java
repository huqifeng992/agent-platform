package com.agentplatform.core.workflow;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * 工作流运行上下文：节点之间传递数据的唯一载体，值必须可 JSON 序列化。
 * 运行时自动注入 {@code runId}（通过 {@link #runId()} 获取）。
 */
public final class WorkflowContext {

    private final String runId;
    private final Map<String, Object> values = new LinkedHashMap<>();

    public WorkflowContext(String runId, Map<String, Object> initialValues) {
        this.runId = Objects.requireNonNull(runId, "runId");
        if (initialValues != null) {
            values.putAll(initialValues);
        }
    }

    public String runId() {
        return runId;
    }

    public void put(String key, Object value) {
        values.put(Objects.requireNonNull(key, "key"), value);
    }

    public Object get(String key) {
        return values.get(key);
    }

    public boolean contains(String key) {
        return values.containsKey(key);
    }

    @SuppressWarnings("unchecked")
    public <T> T require(String key, Class<T> type) {
        Object value = values.get(key);
        if (value == null) {
            throw new IllegalStateException("工作流上下文缺少字段: " + key);
        }
        if (!type.isInstance(value)) {
            throw new IllegalStateException("工作流上下文字段 " + key + " 类型应为 " + type.getSimpleName()
                    + "，实际为 " + value.getClass().getSimpleName());
        }
        return (T) value;
    }

    public String requireString(String key) {
        return require(key, String.class);
    }

    /** 返回不可变快照，用于持久化与对外展示。 */
    public Map<String, Object> snapshot() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(values));
    }
}
