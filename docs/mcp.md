# MCP Server 文档（P2）

`agent-mcp-server` 把营销人群圈选领域的**只读与试算**能力封装为 [Model Context Protocol](https://modelcontextprotocol.io/) 服务端，通过 **stdio** 传输、**JSON-RPC 2.0** 消息与外部 Agent 客户端（Claude Desktop、LangChain4j MCP 客户端、自研 Agent 等）互通。

核心理念不变：**只暴露确定性能力，不暴露写入能力**。MCP 侧仅提供 `list_tags`、`validate_segment`、`estimate_segment`；`submit_segment_plan`（WRITE）只在平台内部工作流中、经过 `request_approval` 人工审批后才允许执行（见 [ADR-0004](adr/0004-workflow-hitl-tools-mcp.md)）。

## 启动

```bash
# 打包（Maven Shade 生成可执行 fat jar）
mvn -q -DskipTests package

# 直接运行：stdin 读请求、stdout 写响应、stderr 打日志
java -jar agent-mcp-server/target/agent-mcp-server-0.3.0-SNAPSHOT.jar
```

- 进程启动后生成 50,000 个合成用户（`seed=42`，与 REST 服务一致，结果可复现）。
- **stdout 只输出 JSON-RPC 协议消息**；所有日志写 stderr，避免污染协议流。
- 按行读取，一行一条 JSON-RPC 消息；空行忽略；遇到非法行返回 `-32700` 而不是退出。

## 支持的方法

| 方法 | 说明 |
|---|---|
| `initialize` | 协议版本协商（客户端传什么版本即回什么，缺省 `2025-06-18`）、声明 `capabilities.tools.listChanged=false`、返回 `serverInfo` 与 `instructions` |
| `ping` | 健康检查，返回空对象 `{}` |
| `tools/list` | 返回 3 个工具的 `name / description / inputSchema` |
| `tools/call` | 调用工具，`params = {name, arguments}`；结果以 `result.content[0].text`（JSON 字符串）返回，`isError=false` |

- **通知（无 `id` 的消息，如 `notifications/initialized`）不返回任何响应**。
- 未知工具 / 缺少必填 `dsl` 参数 → JSON-RPC 协议错误 `-32602`；未知方法 → `-32601`。

## 工具定义

| 工具 | 说明 | 入参 | 返回载荷（`content[0].text` 内的 JSON） |
|---|---|---|---|
| `list_tags` | 列出全部标签元数据 | 无 | `[{name, type, description, allowedValues, min, max, queryable}, ...]`（14 个标签） |
| `validate_segment` | 确定性校验 DSL（只读，不执行圈选） | `dsl`（DSL 对象或 JSON 字符串） | 解析失败：`{valid:false, parseError, errors:[]}`；校验后：`{valid, errors:[{code, path, message}]}` |
| `estimate_segment` | 校验并试算（无副作用） | `dsl` | 解析/校验失败：`{valid:false, ...}`；通过：`{valid:true, totalUsers, matchedCount, reachCount, capped, matchedRate}` |

> `validate_segment` / `estimate_segment` 对**非法 DSL 也返回 `isError=false`**——业务校验失败属于正常结果，错误码放在载荷 JSON 里，便于 Agent 客户端直接读取并反馈给模型修复；只有协议层问题（未知工具、缺参数、内部异常）才用 JSON-RPC `error`。

## 交互示例

以下为实际运行输出（省略无关空白）。

### 1. initialize

```json
{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"doc","version":"1.0"}}}
```

```json
{"jsonrpc":"2.0","id":1,"result":{"protocolVersion":"2025-06-18","capabilities":{"tools":{"listChanged":false}},"serverInfo":{"name":"agent-platform-marketing","version":"0.3.0"},"instructions":"营销人群圈选领域工具（只读与试算）：list_tags、validate_segment、estimate_segment。写入类操作请通过 agent-platform 工作流的审批流程执行。"}}
```

随后客户端通常发送 `{"jsonrpc":"2.0","method":"notifications/initialized"}`，服务端**不响应**。

### 2. tools/list

```json
{"jsonrpc":"2.0","id":2,"method":"tools/list","params":{}}
```

```json
{"jsonrpc":"2.0","id":2,"result":{"tools":[
  {"name":"list_tags","description":"列出全部营销标签元数据（名称、类型、口径、允许取值/范围、是否可圈选）","inputSchema":{"type":"object","properties":{},"required":[]}},
  {"name":"validate_segment","description":"对圈选 DSL 做确定性校验，返回是否合法以及全部错误码（只读，不执行圈选）","inputSchema":{"type":"object","properties":{"dsl":{"type":"object","description":"符合人群圈选 DSL v1.0 的 JSON 对象"}},"required":["dsl"]}},
  {"name":"estimate_segment","description":"校验并试算圈选 DSL，返回总用户数、命中人数、可触达人数（受 maxReach 截断）、是否截断与命中率（无副作用）","inputSchema":{"type":"object","properties":{"dsl":{"type":"object","description":"符合人群圈选 DSL v1.0 的 JSON 对象"}},"required":["dsl"]}}
]}}
```

### 3. tools/call：estimate_segment

```json
{"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"estimate_segment","arguments":{"dsl":{"version":"1.0","logic":"AND","conditions":[{"tag":"user.gender","op":"EQ","value":"F"},{"tag":"user.city","op":"IN","value":["上海"]},{"tag":"behavior.browse_category_30d","op":"CONTAINS","value":"母婴"}]}}}}
```

```json
{"jsonrpc":"2.0","id":3,"result":{"content":[{"type":"text","text":"{\"valid\":true,\"totalUsers\":50000,\"matchedCount\":658,\"reachCount\":658,\"capped\":false,\"matchedRate\":0.01316}"}],"isError":false}}
```

### 4. tools/call：validate_segment（非法枚举）

```json
{"jsonrpc":"2.0","id":4,"method":"tools/call","params":{"name":"validate_segment","arguments":{"dsl":{"version":"1.0","logic":"AND","conditions":[{"tag":"user.gender","op":"EQ","value":"女"}]}}}}
```

```json
{"jsonrpc":"2.0","id":4,"result":{"content":[{"type":"text","text":"{\"valid\":false,\"errors\":[{\"code\":\"VALUE_NOT_ALLOWED\",\"path\":\"conditions[0].value\",\"message\":\"取值 [女] 不在允许枚举内: [F, M, UNKNOWN]\"}]}"}],"isError":false}}
```

## 错误码

| 错误码 | 场景 |
|---|---|
| `-32700` | 请求行不是合法 JSON |
| `-32600` | 不是 JSON 对象，或缺少 `method` |
| `-32601` | 方法不存在 |
| `-32602` | `tools/call` 的 `name` 未知，或 `validate_segment` / `estimate_segment` 缺少 `dsl` |
| `-32603` | 服务端内部异常 |

```json
{"jsonrpc":"2.0","id":9,"error":{"code":-32602,"message":"Unknown tool: delete_all_users"}}
```

## LangChain4j MCP 客户端接入

已使用 LangChain4j 官方 MCP 客户端实测兼容（依赖 `dev.langchain4j:langchain4j-mcp:1.25.1-beta35`）：

```xml
<dependency>
  <groupId>dev.langchain4j</groupId>
  <artifactId>langchain4j-mcp</artifactId>
  <version>1.25.1-beta35</version>
</dependency>
```

```java
StdioMcpTransport transport = StdioMcpTransport.builder()
        .command(List.of("java", "-jar", "agent-mcp-server/target/agent-mcp-server-0.3.0-SNAPSHOT.jar"))
        .logEvents(false)
        .build();

try (McpClient client = new DefaultMcpClient.Builder()
        .transport(transport)
        .clientName("my-agent")
        .build()) {
    List<ToolSpecification> tools = client.listTools();          // list_tags / validate_segment / estimate_segment

    ToolExecutionRequest req = ToolExecutionRequest.builder()
            .id("1")
            .name("estimate_segment")
            .arguments("{\"dsl\":{\"version\":\"1.0\",\"logic\":\"AND\",\"conditions\":[{\"tag\":\"user.city\",\"op\":\"EQ\",\"value\":\"上海\"}]}}")
            .build();
    String result = client.executeTool(req);                      // content[0].text 的 JSON 字符串
}
```

实测结果：`listTools()` 返回 3 个工具；`estimate_segment` 返回 `matchedCount=658`（城市=上海）；`validate_segment` 对 `gender="女"` 返回 `VALUE_NOT_ALLOWED`。

任何兼容 MCP stdio 的客户端（如 Claude Desktop）只需在配置里声明 command 为 `java`、args 为 `["-jar", "<绝对路径>/agent-mcp-server-0.3.0-SNAPSHOT.jar"]` 即可接入。

## 实现说明

- 不依赖官方 MCP Java SDK：0.3.x 早期 SDK 依赖面大且 API 变动频繁；服务端协议面很小（4 个方法），用 Jackson + 手写 JSON-RPC 分发即可，无第三方运行时依赖冲突（仅 Jackson）。
- `McpServerHandler` 只处理协议语义（输入一行、输出 `Optional<String>` 一行），与传输解耦，便于单测（15 个测试覆盖协议协商、通知静默、工具调用、错误码）。
- MCP 与 REST / 工作流共用同一份确定性内核（`SegmentValidator`、`SegmentEngine`、`SyntheticDataGenerator`），不存在两套校验逻辑。
