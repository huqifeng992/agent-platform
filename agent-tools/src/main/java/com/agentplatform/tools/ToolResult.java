package com.agentplatform.tools;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 工具调用结果。
 *
 * @param success 是否成功
 * @param text    人类可读/模型可读的结果文本
 * @param data    结构化结果数据
 * @param error   失败说明；成功时为 null
 */
public record ToolResult(boolean success, String text, Map<String, Object> data, String error) {

    public ToolResult {
        data = data == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(data));
    }

    public static ToolResult ok(String text, Map<String, Object> data) {
        return new ToolResult(true, text, data, null);
    }

    public static ToolResult error(String error) {
        return new ToolResult(false, null, Map.of(), error);
    }
}
