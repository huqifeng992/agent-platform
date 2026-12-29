# ADR-0004：工作流运行时、HITL 审批、工具体系与 MCP

- 状态：已采纳
- 日期：2026-12-29

## 背景

P1 验证了「自然语言 → DSL → 校验反馈自修复 → 试算」的单步 Agent 闭环，但它还只是一个"对话式校验器"：没有多步骤编排、没有工具治理、没有人在回路（HITL）、没有可观测，也无法把 Agent 能力以标准协议提供给外部系统。作为"通用 Agent 平台"作品，P2 需要补齐平台内核：**工作流运行时、人工审批、工具注册与审计、Trace / Token 账本、MCP Server**，并落地一条带真实业务后果（写入方案）的完整链路。

约束：纯 Java 17；不引入重型外部依赖（无数据库、无消息队列）；离线可测；真实模型与离线演示模式都要能跑通。

## 决策

### 1. 顺序节点工作流运行时（`agent-core/workflow`）

- 模型：`WorkflowDefinition(name, List<WorkflowNode>)`，节点实现 `WorkflowNode { id(); type(); execute(WorkflowContext) -> NodeResult }`；节点类型 `LLM / TOOL / GUARD / APPROVAL / HUMAN`。
- `NodeResult` 三种结局：`CONTINUE`（继续下一节点）、`WAIT_APPROVAL`（携带 `PendingApproval` 挂起）、`FAIL`（终止并记录错误）。
- 状态机：`RUNNING → WAITING_APPROVAL → COMPLETED / REJECTED / FAILED`；`RUNNING → FAILED`。非 `WAITING_APPROVAL` 状态执行审批抛 `InvalidRunStateException`（HTTP 409）。
- 运行时（`WorkflowRuntime`）负责：节点异常收敛为 `FAIL`、每节点生成 `TraceSpan`、从 `NodeResult.attributes` 的 `model/inputTokens/outputTokens` 自动累计 token 并写入 `TokenLedger`、每次状态变化保存 `WorkflowRun` 不可变快照（`RunStore`）。
- 选择顺序节点而非 BPMN / 有向图：当前链路是线性审批流，顺序模型的"暂停-恢复"语义最清晰（记录 `waitingNodeId`，审批通过后从 `indexOf(waitingNodeId)+1` 恢复），后续可在 `WorkflowNode` 之上扩展分支而无需推翻运行时。
- 选择自研轻量运行时而非 Camunda/Flowable/Temporal：作品重点是把"Agent 工作流 + HITL"机理讲清楚，引入重型引擎会掩盖核心设计并抬高部署门槛。

### 2. HITL 人工审批

- `APPROVAL` 节点返回 `NodeResult.waitApproval(PendingApproval)`，`PendingApproval(nodeId, title, summary, details, requestedAt)` 中 `details` 为可 JSON 序列化的结构化明细（需求、DSL、命中/触达、预估成本、护栏策略），供审批人决策。
- `POST /api/runs/{runId}/approve|reject` 携带 `actor / comment`（均可选，缺省审批人 `web-user`）。
- 审批动作本身留痕：向 Span 列表追加一条 `HUMAN` Span（`approved / actor / comment / waitedMs`），并把 `approval` 记录写进上下文；拒绝时运行进入 `REJECTED`、不执行任何后续节点、**不产生任何写入**。
- 审批通过后从审批节点的下一个节点恢复执行；WRITE 工具调用主体记为 `human:<actor>`，DRY_RUN 工具记为 `system:agent`，审计中能区分"机器做的"与"人批准的"。

### 3. 工具注册中心（`agent-tools`）

- `ToolRegistry` 统一注册/调用/审计：`ToolDefinition(name, description, access, requiresApproval, inputSchema)` + `ToolHandler`。
- **读写分级**：`READ`（只读查询）、`DRY_RUN`（试算，无副作用）、`WRITE`（有业务后果）。`submit_segment_plan` 标记 `WRITE + requiresApproval=true`。分级与审批标记是"能力边界"的元数据，供工作流、MCP 暴露策略、审计与后续自动策略（如禁止 MCP 暴露 WRITE）共同使用。
- 调用纪律：未注册工具抛 `ToolNotFoundException`；缺少 `inputSchema.required` 必填字段抛 `ToolInputException`（编程/配置错误，快速失败）；handler 的业务失败与运行时异常统一收敛为 `ToolResult.error(...)`，**不向上抛**，并写入审计日志 `ToolAuditEntry(seq, toolName, access, runId, actor, success, latencyMs, timestamp, error)`。
- 营销域工具（`MarketingTools.register`）：`list_tags`、`get_tag_detail`、`validate_segment`（READ）；`estimate_segment`（DRY_RUN）；`submit_segment_plan`（WRITE，内部再次校验 DSL，不信任调用方；通过后落 `SegmentPlanRepository`，编号 `PLAN-0001` 递增）。
- 审批与写入的约束顺序：`requiresApproval` 目前由工作流拓扑保证（WRITE 工具只出现在 `request_approval` 之后的节点），而不是在 `ToolRegistry` 内做运行时门禁——保持注册中心无状态、易测；后续若工具数量增多，可在 `ToolInvocationContext` 上增加审批令牌做集中门禁。

### 4. 方案审批工作流 `segment-plan`（`agent-app`）

```
generate_dsl (LLM, SegmentAgent 含自修复)
  → estimate_segment (TOOL/DRY_RUN)
  → guard_check (GUARD: 命中 0 人或 预估成本 reach×unitCost > budgetCap → FAIL)
  → request_approval (APPROVAL, 挂起 → WAITING_APPROVAL)
  → [人工 approve] submit_plan (TOOL/WRITE) → COMPLETED / PLAN-xxxx
  → [人工 reject] REJECTED（无写入）
```

- 护栏（`PlanPolicy(unitCostYuan, budgetCapYuan)`，默认 0.5 元/人、上限 50,000 元）放在 LLM 与审批之间：**先确定性拦截，再交给人审批**，人审批看到的成本数字与拦截口径一致。
- 本工作流是"平台内核 + 营销外壳"的分层示范：运行时、工具注册、审计、账本均为通用组件，营销只是其中一组节点与工具实现。

### 5. 可观测（`agent-observe`）

- `TraceSpan(spanId, nodeId, nodeType, status OK|FAILED|WAITING, startedAt, latencyMs, attributes, error)` 是节点级最小观测单元；`attributes` 记录业务与模型指标（model、tokens、attempts、selfRepaired、matchedCount、estimatedCost、tool、access、planId 等）。
- `TokenLedger` 按全局 / 模型 / 运行三个维度汇总 token 调用次数与消耗，REST `/api/ledger` 暴露。
- 当前为进程内存储（`CopyOnWriteArrayList` + `InMemoryRunStore`），重启即清空；PostgreSQL + OpenTelemetry/Langfuse 导出列入后续路线，JSON 视图结构已按可迁移设计。

### 6. MCP Server（`agent-mcp-server`）

- 传输选 **stdio**、协议 **JSON-RPC 2.0**，实现 `initialize / ping / tools/list / tools/call` 四个方法；无 `id` 的通知不响应。
- **自研协议处理而不依赖官方 MCP Java SDK**：调研时 `io.modelcontextprotocol.sdk:mcp:2.2.1` 为聚合空壳、核心在 `mcp-core` 且新版包结构与 API 变动较大；服务端协议面极小，用 Jackson 手写分发（约 300 行）依赖更少、更可控。兼容性不靠口头声明：已用 **LangChain4j 官方 MCP 客户端**（`langchain4j-mcp:1.25.1-beta35` 的 `DefaultMcpClient + StdioMcpTransport`）对 fat jar 实测通过。
- **只暴露只读与试算工具**（`list_tags`、`validate_segment`、`estimate_segment`），刻意不暴露 `submit_segment_plan`：MCP 客户端多为外部/第三方 Agent，不能绕过平台的人工审批直接产生写入；需要写入时走平台工作流。
- 业务失败（非法 DSL 等）以 `isError=false` + 载荷 JSON 中的 `valid=false/errors` 返回，协议层错误才用 JSON-RPC `error`（-32700/-32600/-32601/-32602/-32603）。这样外部 Agent 能像平台内部一样读取错误码并自修复。
- 用 Maven Shade 打成可执行 fat jar（stdout 仅协议消息、日志走 stderr），客户端只需 `java -jar` 即可拉起。

## 后果

- 正面：
  - 平台具备可解释的「LLM 生成 → 确定性试算 → 护栏 → 人工审批 → 审计化写入」全链路，且每一步都有 Span、Token 与工具审计可查；
  - 工具分级 + MCP 只读暴露形成清晰的能力边界，"模型不能直接造成业务后果"由架构保证而非提示词约束；
  - 离线（`LLM_PROVIDER=fake`）可完整回归 145 个测试；真实模型（DeepSeek 等）可端到端跑通并得到 `WAITING_APPROVAL → approve → COMPLETED` 的真实轨迹。
- 代价与遗留：
  - 运行记录、方案、审计、账本均为进程内存储，重启丢失；持久化（PostgreSQL）与分布式运行恢复尚未实现；
  - 工作流定义目前仅支持线性节点，无条件分支、并行、循环与超时自动处理；审批过期/超时策略未实现；
  - `requiresApproval` 的强制依赖工作流拓扑而非运行时集中门禁；`ToolRegistry` 尚无权限体系（谁可调用哪个工具）；
  - MCP 服务端未实现 `resources` / `prompts` / 流式等高级能力，协议版本协商为回显客户端请求版本。
