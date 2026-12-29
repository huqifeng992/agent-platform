# API 文档（P1 / P2）

所有接口返回 JSON，基础路径 `/api`。服务默认监听 `8080`。P1 提供单步圈选生成；P2 提供方案审批工作流、HITL 审批、可观测查询与方案列表。

## 接口总览

| 方法 | 路径 | 阶段 | 说明 |
|---|---|---|---|
| POST | `/api/segment/generate` | P1 | 自然语言 → DSL → 校验自修复 → 试算（单步） |
| GET | `/api/tags` | P1 | 标签目录 |
| GET | `/api/meta` | P1 | 运行环境信息 |
| POST | `/api/workflows/segment-plan/runs` | P2 | 启动「方案审批」工作流，执行至等待审批 |
| GET | `/api/runs` | P2 | 运行列表（按创建时间倒序） |
| GET | `/api/runs/{runId}` | P2 | 运行详情 |
| POST | `/api/runs/{runId}/approve` | P2 | 人工审批通过并恢复执行 |
| POST | `/api/runs/{runId}/reject` | P2 | 人工审批拒绝并终止 |
| GET | `/api/audit/tools` | P2 | 工具调用审计日志（可按 `runId` 过滤） |
| GET | `/api/ledger` | P2 | Token 账本 |
| GET | `/api/plans` | P2 | 已提交的方案列表 |

---

## P1

### POST /api/segment/generate

把自然语言圈选需求交给 Agent 执行：生成 DSL → 确定性校验 → 校验失败自动回传错误码修复（最多 `AGENT_MAX_ATTEMPTS` 次）→ 通过后试算。

#### 请求

```json
{"query": "近30天浏览过母婴、还没下单的上海女性，排除近7天领过券的"}
```

`query` 不能为空，否则返回 `400`。

#### 响应

```json
{
  "success": true,
  "query": "近30天浏览过母婴、还没下单的上海女性，排除近7天领过券的",
  "modelName": "deepseek-chat",
  "failureReason": "NONE",
  "errorMessage": null,
  "dsl": { "version": "1.0", "logic": "AND", "conditions": [], "excludes": null, "maxReach": 100000 },
  "attempts": [
    {
      "attempt": 1,
      "valid": false,
      "parseError": null,
      "validationErrors": [
        {"code": "VALUE_NOT_ALLOWED", "path": "conditions[0].value", "message": "取值 [女] 不在允许枚举内: [F, M, UNKNOWN]"}
      ],
      "inputTokens": 1073,
      "outputTokens": 197,
      "latencyMs": 1850,
      "rawOutput": "{...模型原始输出...}",
      "extractedJson": "{...提取后的 JSON 文本...}"
    }
  ],
  "estimate": {
    "totalUsers": 50000,
    "matchedCount": 369,
    "reachCount": 369,
    "capped": false,
    "matchedRate": 0.00738,
    "sample": [
      {"id": 76, "gender": "F", "city": "上海", "age": 37, "memberLevel": "SILVER",
       "browseCategories30d": ["母婴", "数码"], "paidOrderCount7d": 0, "claimedCoupon7d": 0, "marketingOptOut": false}
    ]
  },
  "totalInputTokens": 2146,
  "totalOutputTokens": 421,
  "totalLatencyMs": 4120
}
```

| 字段 | 说明 |
|---|---|
| `success` | 是否最终得到通过校验的 DSL 并完成试算 |
| `modelName` | 模型名（离线演示网关为 `demo-scripted`） |
| `failureReason` | `NONE` / `MODEL_ERROR` / `PARSE_ERROR` / `VALIDATION_FAILED` |
| `errorMessage` | 失败说明；成功时为 null |
| `dsl` | 最终通过校验的 DSL；失败时为 null |
| `attempts[]` | 每次尝试的记录：`valid`、`parseError`、`validationErrors[]`（错误码/路径/说明）、token、耗时、原始输出 |
| `estimate` | 试算结果：`totalUsers`、`matchedCount`、`reachCount`（受 maxReach 截断）、`capped`、`matchedRate`、`sample[]`；失败时为 null |
| `totalInputTokens` / `totalOutputTokens` / `totalLatencyMs` | 整次执行累计消耗与耗时 |

> 模型调用失败（鉴权、超时、网络等）不返回 5xx，而是 `200` + `success=false` + `failureReason=MODEL_ERROR`，并保留此前已完成的尝试记录，便于前端展示与后续评测统计。

### GET /api/tags

返回标签目录（14 个合成标签）：标签名、类型、口径说明、允许取值、数值范围、`queryable`（`risk.blacklist` 为 `false`，校验器会拒绝）。

### GET /api/meta

```json
{"modelName": "demo-scripted", "provider": "fake", "datasetSize": 50000, "maxAttempts": 3}
```

前端用于展示运行环境。

---

## P2

### 工作流 `segment-plan`

```
generate_dsl (LLM) → estimate_segment (TOOL/DRY_RUN) → guard_check (GUARD) → request_approval (APPROVAL) → [人工 approve] submit_plan (TOOL/WRITE)
```

- 状态机：`RUNNING → WAITING_APPROVAL → COMPLETED / REJECTED / FAILED`；`RUNNING → FAILED`
- 护栏节点：命中 0 人，或预估成本 `reachCount × unitCostYuan` 超过 `budgetCapYuan` → `FAILED`（不会进入审批）
- `generate_dsl` 失败（模型错误 / 解析失败 / 校验自修复超限）→ `FAILED`
- 拒绝或失败时**不产生任何写入**（`/api/plans` 无新增、无 WRITE 审计）

### POST /api/workflows/segment-plan/runs

启动工作流并同步执行到 `WAITING_APPROVAL`（或 `FAILED`）。

#### 请求

```json
{"query": "近30天浏览过母婴、还没下单的上海女性，排除近7天领过券的"}
```

`query` 为空返回 `400`。

#### 响应（`WAITING_APPROVAL` 示例，节选）

```json
{
  "runId": "run-c77933b330",
  "workflowName": "segment-plan",
  "status": "WAITING_APPROVAL",
  "query": "近30天浏览过母婴、还没下单的上海女性，排除近7天领过券的",
  "context": {
    "dsl": {"version": "1.0", "logic": "AND", "conditions": [], "excludes": null, "maxReach": 100000},
    "dslJson": "{...}",
    "attempts": [
      {"attempt": 1, "valid": false, "parseError": null, "validationErrorCodes": ["VALUE_NOT_ALLOWED"]},
      {"attempt": 2, "valid": true, "parseError": null, "validationErrorCodes": []}
    ],
    "estimate": {"valid": true, "totalUsers": 5000, "matchedCount": 30, "reachCount": 30, "capped": false, "matchedRate": 0.006, "sample": []},
    "estimatedCost": 15.0,
    "guardPolicy": {"unitCostYuan": 0.5, "budgetCapYuan": 50000.0, "passed": true}
  },
  "pendingApproval": {
    "nodeId": "request_approval",
    "title": "提交营销圈选方案审批",
    "summary": "预计命中 30 人，可触达 30 人，预估权益成本 ¥15.00，请确认是否提交投放方案",
    "details": {
      "query": "近30天浏览过母婴、还没下单的上海女性，排除近7天领过券的",
      "dsl": {"version": "1.0", "logic": "AND", "conditions": []},
      "dslJson": "{...}",
      "matchedCount": 30,
      "reachCount": 30,
      "capped": false,
      "estimatedCost": 15.0,
      "guardPolicy": {"unitCostYuan": 0.5, "budgetCapYuan": 50000.0, "passed": true}
    },
    "requestedAt": 1798523846847
  },
  "spans": [
    {"spanId": "span-1", "nodeId": "generate_dsl", "nodeType": "LLM", "status": "OK", "latencyMs": 39,
     "attributes": {"model": "demo-scripted", "inputTokens": 2421, "outputTokens": 394, "attempts": 2, "selfRepaired": true}, "error": null},
    {"spanId": "span-2", "nodeId": "estimate_segment", "nodeType": "TOOL", "status": "OK", "latencyMs": 4,
     "attributes": {"tool": "estimate_segment", "access": "DRY_RUN", "matchedCount": 30, "reachCount": 30, "capped": false}, "error": null},
    {"spanId": "span-3", "nodeId": "guard_check", "nodeType": "GUARD", "status": "OK", "latencyMs": 0,
     "attributes": {"reachCount": 30, "estimatedCost": 15.0, "unitCostYuan": 0.5, "budgetCapYuan": 50000.0, "passed": true}, "error": null},
    {"spanId": "span-4", "nodeId": "request_approval", "nodeType": "APPROVAL", "status": "WAITING", "latencyMs": 0,
     "attributes": {"title": "提交营销圈选方案审批", "reachCount": 30, "estimatedCost": 15.0}, "error": null}
  ],
  "errorMessage": null,
  "totalInputTokens": 2421,
  "totalOutputTokens": 394,
  "createdAt": 1798523846847,
  "updatedAt": 1798523846847
}
```

| 字段 | 说明 |
|---|---|
| `runId` | 运行 ID，格式 `run-` + 10 位十六进制 |
| `status` | `RUNNING` / `WAITING_APPROVAL` / `COMPLETED` / `REJECTED` / `FAILED` |
| `context` | 工作流上下文快照：`query`、`dsl`、`dslJson`、`attempts`、`estimate`、`estimatedCost`、`guardPolicy`；审批后追加 `approval`（`approved/actor/comment/decidedAt`），完成后追加 `plan` |
| `pendingApproval` | 待审批载荷（仅 `WAITING_APPROVAL` 非空）：`nodeId`、`title`、`summary`、`details`、`requestedAt` |
| `spans[]` | 节点级 Trace：`spanId`（`span-1` 递增）、`nodeId`、`nodeType`（`LLM/TOOL/GUARD/APPROVAL/HUMAN`）、`status`（`OK/FAILED/WAITING`）、`startedAt`、`latencyMs`、`attributes`、`error` |
| `errorMessage` | `FAILED` / `REJECTED` 时的原因；其余为 null |
| `totalInputTokens` / `totalOutputTokens` | 本次运行累计 token |

### GET /api/runs

运行列表（最新在前）：

```json
[
  {
    "runId": "run-c77933b330",
    "workflowName": "segment-plan",
    "status": "COMPLETED",
    "query": "近30天浏览过母婴、还没下单的上海女性，排除近7天领过券的",
    "spanCount": 6,
    "totalInputTokens": 2421,
    "totalOutputTokens": 394,
    "createdAt": 1798523846847,
    "updatedAt": 1798523847078
  }
]
```

### GET /api/runs/{runId}

返回与启动接口相同结构的 `WorkflowRunView`；`runId` 不存在返回 `404`。

### POST /api/runs/{runId}/approve

审批通过：记录人工决策 Span（`nodeType=HUMAN`、`nodeId=request_approval`），从审批节点的下一节点恢复执行，直至 `COMPLETED` 或 `FAILED`。

请求体（`actor`、`comment` 均可选；`actor` 缺省为 `web-user`）：

```json
{"actor": "运营小王", "comment": "同意投放"}
```

响应（`COMPLETED` 示例，节选审批后的两个 Span 与 `context` 中的新增项）：

```json
{
  "runId": "run-c77933b330",
  "workflowName": "segment-plan",
  "status": "COMPLETED",
  "pendingApproval": null,
  "spans": [
    {"spanId": "span-1", "nodeId": "generate_dsl", "nodeType": "LLM", "status": "OK"},
    {"spanId": "span-2", "nodeId": "estimate_segment", "nodeType": "TOOL", "status": "OK"},
    {"spanId": "span-3", "nodeId": "guard_check", "nodeType": "GUARD", "status": "OK"},
    {"spanId": "span-4", "nodeId": "request_approval", "nodeType": "APPROVAL", "status": "WAITING"},
    {"spanId": "span-5", "nodeId": "request_approval", "nodeType": "HUMAN", "status": "OK", "latencyMs": 0,
     "attributes": {"approved": true, "actor": "运营小王", "comment": "同意投放", "waitedMs": 183}, "error": null},
    {"spanId": "span-6", "nodeId": "submit_plan", "nodeType": "TOOL", "status": "OK", "latencyMs": 3,
     "attributes": {"tool": "submit_segment_plan", "access": "WRITE", "approvedBy": "运营小王", "planId": "PLAN-0001", "status": "SUBMITTED"}, "error": null}
  ],
  "context": {
    "approval": {"approved": true, "actor": "运营小王", "comment": "同意投放", "decidedAt": 1798523847075},
    "plan": {"planId": "PLAN-0001", "runId": "run-c77933b330", "query": "...", "dslJson": "{...}",
             "matchedCount": 30, "reachCount": 30, "estimatedCost": 15.0, "submittedBy": "运营小王", "status": "SUBMITTED", "createdAt": 1798523847078}
  },
  "errorMessage": null
}
```

- `runId` 不存在 → `404`
- 运行当前状态不是 `WAITING_APPROVAL`（如已 `COMPLETED` / `REJECTED` / `FAILED`）→ `409`，`{"error": "运行 run-xxx 当前状态为 COMPLETED，不能执行审批操作"}`
- 审批通过后若 `submit_plan` 执行失败（如工具异常），运行进入 `FAILED`，`errorMessage` 给出原因

### POST /api/runs/{runId}/reject

审批拒绝：追加 `HUMAN` Span（`approved=false`），运行进入 `REJECTED`，`errorMessage` 为 `审批被拒绝: <comment>`（无 comment 时为 `审批被拒绝`）。**不执行后续节点、不产生方案**。

```json
{"actor": "运营小王", "comment": "预算超标，暂不投放"}
```

### GET /api/audit/tools?runId={runId}

工具调用审计日志（按调用顺序），`runId` 省略时返回全部：

```json
[
  {"seq": 1, "toolName": "estimate_segment", "access": "DRY_RUN", "runId": "run-c77933b330",
   "actor": "system:agent", "success": true, "latencyMs": 4, "timestamp": 1798523846891, "error": null},
  {"seq": 2, "toolName": "submit_segment_plan", "access": "WRITE", "runId": "run-c77933b330",
   "actor": "human:运营小王", "success": true, "latencyMs": 3, "timestamp": 1798523847078, "error": null}
]
```

| 字段 | 说明 |
|---|---|
| `seq` | 全局递增序号 |
| `toolName` | 工具名：`list_tags` / `get_tag_detail` / `validate_segment`（READ）、`estimate_segment`（DRY_RUN）、`submit_segment_plan`（WRITE） |
| `access` | `READ` / `DRY_RUN` / `WRITE` |
| `actor` | 调用主体：`system:agent`（工作流自动执行）或 `human:<审批人>`（人工批准后的写入） |
| `success` / `latencyMs` / `error` / `timestamp` | 执行结果、耗时（毫秒）、失败原因、时间戳（epoch millis） |

### GET /api/ledger

Token 账本（全局汇总、按模型汇总、逐条明细）：

```json
{
  "summary": {"totalInputTokens": 2421, "totalOutputTokens": 394, "totalCalls": 1},
  "byModel": {
    "demo-scripted": {"totalInputTokens": 2421, "totalOutputTokens": 394, "totalCalls": 1}
  },
  "entries": [
    {"runId": "run-c77933b330", "nodeId": "generate_dsl", "model": "demo-scripted",
     "inputTokens": 2421, "outputTokens": 394, "timestamp": 1798523846886}
  ]
}
```

### GET /api/plans

已提交的方案列表（仅审批通过且 `submit_plan` 成功的运行才会产生）：

```json
[
  {
    "planId": "PLAN-0001",
    "runId": "run-c77933b330",
    "query": "近30天浏览过母婴、还没下单的上海女性，排除近7天领过券的",
    "dslJson": "{...}",
    "matchedCount": 30,
    "reachCount": 30,
    "estimatedCost": 15.0,
    "submittedBy": "运营小王",
    "status": "SUBMITTED",
    "createdAt": 1798523847078
  }
]
```

---

## 错误响应

所有错误响应统一为 `{"error": "说明"}`：

| 状态码 | 场景 | 响应体示例 |
|---|---|---|
| 400 | `query` 为空 | `{"error": "query 不能为空"}` |
| 400 | 请求体不是合法 JSON | `{"error": "请求体不是合法 JSON"}` |
| 404 | 运行不存在 | `{"error": "运行不存在: run-nope"}` |
| 404 | 工作流不存在 | `{"error": "工作流不存在: xxx"}` |
| 409 | 运行状态不允许审批（非 `WAITING_APPROVAL`） | `{"error": "运行 run-xxx 当前状态为 COMPLETED，不能执行审批操作"}` |
| 500 | 未预期异常（详情只记录服务端日志） | `{"error": "服务内部错误，请查看服务端日志"}` |

> 运行记录、方案、审计与 Token 账本均保存在进程内存中，服务重启后清空（持久化列入后续路线图）。
