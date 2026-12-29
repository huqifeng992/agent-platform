package com.agentplatform.tools;

import java.util.Map;

/** 工具执行逻辑。 */
@FunctionalInterface
public interface ToolHandler {

    ToolResult handle(Map<String, Object> input);
}
