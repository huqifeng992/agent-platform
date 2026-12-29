# API 文档（P1）

所有接口返回 JSON，基础路径 `/api`。服务默认监听 `8080`。

## POST /api/segment/generate

把自然语言圈选需求交给 Agent 执行：生成 DSL → 确定性校验 → 校验失败自动回传错误码修复（最多 `AGENT_MAX_ATTEMPTS` 次）→ 通过后试算。

### 请求

```json
{"query": "近30天浏览过母婴、还没下单的上海女性，排除近7天领过券的"}
```

`query` 不能为空，否则返回 `400`。

### 响应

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

## GET /api/tags

返回标签目录（14 个合成标签）：标签名、类型、口径说明、允许取值、数值范围、`queryable`（`risk.blacklist` 为 `false`，校验器会拒绝）。

## GET /api/meta

```json
{"modelName": "demo-scripted", "provider": "fake", "datasetSize": 50000, "maxAttempts": 3}
```

前端用于展示运行环境。

## 错误响应

| 状态码 | 场景 | 响应体示例 |
|---|---|---|
| 400 | query 为空 | `{"error": "query 不能为空"}` |
| 400 | 请求体不是合法 JSON | `{"error": "请求体不是合法 JSON"}` |
| 500 | 未预期异常（详情只记录服务端日志） | `{"error": "服务内部错误，请查看服务端日志"}` |
