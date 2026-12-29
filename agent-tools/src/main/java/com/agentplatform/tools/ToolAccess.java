package com.agentplatform.tools;

/** 工具访问级别：只读 / 试算（无副作用）/ 写入（需审批）。 */
public enum ToolAccess {
    READ,
    DRY_RUN,
    WRITE
}
