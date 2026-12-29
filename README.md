# agent-platform

纯 Java 的 Agent 应用平台：以**营销智能配置（人群圈选 / 活动方案审批）**为业务外壳，内核是可复用的通用 Agent 平台能力——模型网关、工作流运行时（含 HITL 人工审批）、工具注册中心、护栏、可观测（Trace + Token 账本）、评测与反馈飞轮。

核心理念：**概率映射 + 确定性执行**。LLM 只负责把自然语言映射为结构化 DSL；校验、试算、工具调用、审批与写入全部由确定性代码裁决。

## 当前状态

- ✅ **P0 确定性内核**：人群圈选 DSL v1.0、15 个错误码的校验器、圈选引擎、合成数据生成器、CLI 演示
- ✅ **P1 最小 Agent 闭环**：LangChain4j 接入，「自然语言 → DSL → 确定性校验 → 错误码反馈自修复 → 试算」+ Spring Boot API + Vue 控制台
- ✅ **P2 平台内核**：工作流运行时（暂停/恢复 + HITL）、工具注册中心（读写分级 + 审计）、Trace Span、Token 账本、MCP Server（stdio）、方案审批工作流与前端控制台
- 自动化测试：**145 个**（全部离线可跑）

### P2 新增能力

| 能力 | 说明 |
|---|---|
| 工作流运行时（`agent-core/workflow`） | 顺序节点编排；状态机 `RUNNING → WAITING_APPROVAL → COMPLETED / REJECTED / FAILED`；节点级 Trace Span；Token 自动累计入账；审批通过从下一节点恢复，拒绝/失败终止 |
| 人工审批 HITL | `request_approval` 节点挂起工作流并产出 `PendingApproval` 载荷，`POST /api/runs/{runId}/approve|reject` 决策并留痕（审批人、意见、等待时长） |
| 工具注册中心（`agent-tools`） | `ToolRegistry`：JSON Schema 必填校验、`READ / DRY_RUN / WRITE` 读写分级、`requiresApproval` 标记、统一调用、审计日志（工具、级别、主体、耗时、成败）与异常收敛 |
| 营销域工具 | `list_tags` `get_tag_detail` `validate_segment`（READ）、`estimate_segment`（DRY_RUN）、`submit_segment_plan`（WRITE，仅审批通过后由工作流执行） |
| 方案审批工作流 | `generate_dsl`(LLM) → `estimate_segment`(TOOL) → `guard_check`(GUARD 预算/零命中拦截) → `request_approval`(APPROVAL) → `submit_plan`(TOOL/WRITE) |
| 可观测（`agent-observe`） | 每个节点的 Trace Span（类型/状态/耗时/属性/错误）；Token 账本按全局/模型/运行汇总；REST 查询 + 前端面板 |
| MCP Server（`agent-mcp-server`） | 纯 Java 实现 JSON-RPC 2.0 over stdio：`initialize` / `ping` / `tools/list` / `tools/call`，暴露只读与试算工具，已用 LangChain4j MCP 客户端实测兼容 |
| 前端控制台升级 | P2「方案审批工作流」与 P1「圈选生成」双标签页；审批卡片、Span 时间线、运行记录、Token 账本、工具审计 |

## 快速开始

环境要求：JDK 17+、Maven 3.9+、Node 20+（仅构建前端需要）。

```bash
# 1. 运行全部测试（离线可跑）
mvn test

# 2. 构建前端（产物输出到 agent-server 的静态资源目录，已 gitignore）
cd frontend && npm install && npm run build && cd ..

# 3. 打包
mvn -q -DskipTests package

# 4. 离线演示模式（无需 API Key）
LLM_PROVIDER=fake java -jar agent-server/target/agent-server-0.3.0-SNAPSHOT.jar
# 打开 http://localhost:8080
```

接入真实模型（OpenAI 兼容协议：DeepSeek / 通义千问 / OpenAI / Ollama）：

```bash
export LLM_API_KEY=sk-xxxx
export LLM_BASE_URL=https://api.deepseek.com/v1
export LLM_MODEL=deepseek-chat
java -jar agent-server/target/agent-server-0.3.0-SNAPSHOT.jar
```

也可以把本地密钥放在仓库根目录的 `config/application.yml`（已 gitignore，Spring Boot 启动时自动加载，优先级高于 classpath 配置）：

```yaml
agent:
  llm:
    provider: openai
    base-url: https://api.deepseek.com/v1
    api-key: sk-xxxx
    model-name: deepseek-chat
```

| 服务 | `LLM_BASE_URL` | `LLM_MODEL` 示例 |
|---|---|---|
| DeepSeek | `https://api.deepseek.com/v1` | `deepseek-chat` |
| 通义千问（兼容模式） | `https://dashscope.aliyuncs.com/compatible-mode/v1` | `qwen-plus` / `qwen-turbo` |
| OpenAI | `https://api.openai.com/v1` | `gpt-4o-mini` |
| Ollama（本地） | `http://localhost:11434/v1` | 本地模型名（`LLM_API_KEY` 填任意非空值） |

前端开发模式（热更新，`/api` 自动代理到 8080）：

```bash
# 终端 1：启动后端
LLM_PROVIDER=fake java -jar agent-server/target/agent-server-0.3.0-SNAPSHOT.jar
# 终端 2：启动前端
cd frontend && npm run dev   # http://localhost:5173
```

### 配置项（环境变量）

| 变量 | 默认值 | 说明 |
|---|---|---|
| `LLM_PROVIDER` | `openai` | `openai` = OpenAI 兼容协议；`fake` = 离线演示网关 |
| `LLM_BASE_URL` | `https://api.deepseek.com/v1` | 模型服务地址 |
| `LLM_API_KEY` | 空 | provider=openai 时必填，缺失会启动失败并提示 |
| `LLM_MODEL` | `deepseek-chat` | 模型名 |
| `LLM_TEMPERATURE` | `0.0` | 采样温度 |
| `LLM_MAX_TOKENS` | `1200` | 最大输出 token |
| `LLM_TIMEOUT_SECONDS` | `60` | 单次调用超时 |
| `LLM_MAX_RETRIES` | `1` | SDK 内部网络重试次数 |
| `AGENT_MAX_ATTEMPTS` | `3` | 校验反馈自修复最大尝试次数（含首次） |
| `AGENT_DATASET_SIZE` | `50000` | 启动时生成的合成用户数 |
| `AGENT_SEED` | `42` | 合成数据随机种子 |
| `AGENT_SAMPLE_SIZE` | `5` | 试算结果返回的样本数 |
| `AGENT_PLAN_UNIT_COST` | `0.5` | 方案预估单人权益成本（元/人） |
| `AGENT_PLAN_BUDGET_CAP` | `50000` | 单方案预算上限（元），护栏超限即拦截 |

## API 速览

```bash
# P1：单步生成
curl -s -X POST http://localhost:8080/api/segment/generate \
  -H 'Content-Type: application/json' \
  -d '{"query":"近30天浏览过母婴、还没下单的上海女性，排除近7天领过券的"}'

# P2：启动方案审批工作流（返回 WAITING_APPROVAL + runId）
curl -s -X POST http://localhost:8080/api/workflows/segment-plan/runs \
  -H 'Content-Type: application/json' \
  -d '{"query":"近30天浏览过母婴、还没下单的上海女性，排除近7天领过券的"}'

# 审批通过（或 /reject 拒绝）→ 执行 WRITE 工具提交方案
curl -s -X POST http://localhost:8080/api/runs/{runId}/approve \
  -H 'Content-Type: application/json' \
  -d '{"actor":"运营小王","comment":"同意投放"}'

# 可观测与平台数据
curl -s http://localhost:8080/api/runs
curl -s http://localhost:8080/api/runs/{runId}
curl -s "http://localhost:8080/api/audit/tools?runId={runId}"
curl -s http://localhost:8080/api/ledger
curl -s http://localhost:8080/api/plans
curl -s http://localhost:8080/api/tags
curl -s http://localhost:8080/api/meta
```

完整字段说明见 [docs/api.md](docs/api.md)。

## MCP Server

`agent-mcp-server` 提供 stdio 传输的 MCP 服务，把营销领域**只读与试算**能力暴露给外部 Agent 客户端（不暴露 WRITE 工具）：

```bash
mvn -q -DskipTests package
java -jar agent-mcp-server/target/agent-mcp-server-0.3.0-SNAPSHOT.jar
```

工具：`list_tags`、`validate_segment`、`estimate_segment`。协议细节、JSON-RPC 示例与 LangChain4j 客户端接入见 [docs/mcp.md](docs/mcp.md)。

## 模块规划

| 模块 | 职责 | 状态 |
|---|---|---|
| `domain-marketing` | 合成数据、圈选 DSL、校验器、圈选引擎（业务外壳的确定性内核） | ✅ P0 |
| `agent-observe` | Trace Span 模型、Token 账本 | ✅ P2 |
| `agent-tools` | 工具注册中心、读写分级、统一调用与审计 | ✅ P2 |
| `agent-core` | 模型网关抽象、LangChain4j 接入、离线演示网关、工作流运行时（含 HITL） | ✅ P1 / P2 |
| `agent-app` | 圈选 Agent 编排、营销域工具集、方案审批工作流定义、方案仓库 | ✅ P1 / P2 |
| `agent-server` | REST API、HITL 审批接口、可观测查询、前端静态资源托管 | ✅ P1 / P2 |
| `agent-mcp-server` | MCP Server（stdio，JSON-RPC 2.0） | ✅ P2 |
| `agent-eval` | 评测框架：黄金集、确定性断言、LLM-as-judge、回归对比、CI gate | 规划中（P3） |
| `agent-feedback` | 反馈采集、diff、失败归因、数据集沉淀 | 规划中（P4） |
| `agent-guard` | 通用护栏抽象（当前校验器/预算护栏已分别在领域与工作流节点内实现） | 规划中 |

## 架构示意

```
                 ┌────────────────────────── agent-server (REST + 静态前端) ──────────────────────────┐
                 │  /api/segment/generate   /api/workflows/segment-plan/runs   /api/runs/{id}/approve   │
                 │  /api/runs  /api/audit/tools  /api/ledger  /api/plans  /api/tags  /api/meta           │
                 └───────────┬──────────────────────────────┬──────────────────────────────────────────┘
                             │                              │
                     SegmentAgent (P1)             WorkflowRuntime (P2, HITL)
                             │                              │
                 ┌───────────┴───────────────┐      ┌───────┴──────────────┐
                 │ generate_dsl(LLM)         │      │ estimate_segment(TOOL)│→ ToolRegistry → 审计日志
                 │ 校验失败→反馈→重试        │      │ guard_check(GUARD)    │→ 预算/零命中拦截
                 │ estimate 试算             │      │ request_approval ─────┼─→ WAITING_APPROVAL（暂停）
                 └───────────┬───────────────┘      │ HUMAN 决策 → submit_plan(WRITE) → SegmentPlanRepository
                             │                      └───────┬──────────────┘
                 ┌───────────┴──────────────────────────────┴──────────────┐
                 │ agent-core: ModelGateway(LangChain4j) · WorkflowRuntime  │
                 │ agent-observe: TraceSpan · TokenLedger                  │
                 └───────────────────────────┬─────────────────────────────┘
                                             │
                                   domain-marketing（DSL / 校验器 / 引擎 / 合成数据）
                                             ▲
                          agent-mcp-server（stdio MCP：只读 + 试算工具）
```

## 技术栈

- **已使用**：Java 17、Maven 多模块、Jackson、LangChain4j 1.25.1、Spring Boot 3.5、JUnit 5、AssertJ、Vite + Vue 3
- **后续阶段**：PostgreSQL + pgvector（运行记录与知识库持久化）、OpenTelemetry → Langfuse、Docker Compose、评测与反馈模块

## 文档

- [PRD](docs/PRD.md) — 业务背景、核心流程、范围与指标
- [圈选 DSL 规范](docs/segment-dsl-spec.md) — 字段、操作符矩阵、校验规则与错误码
- [API 文档](docs/api.md) — P1 / P2 REST API 字段说明
- [MCP Server 文档](docs/mcp.md) — 协议交互、工具定义、LangChain4j 客户端接入
- [ADR-0001 确定性内核优先](docs/adr/0001-deterministic-core-first.md)
- [ADR-0002 技术栈选型](docs/adr/0002-tech-stack.md)
- [ADR-0003 校验反馈自修复闭环与模型网关](docs/adr/0003-validation-feedback-repair-loop.md)
- [ADR-0004 工作流运行时、HITL、工具体系与 MCP](docs/adr/0004-workflow-hitl-tools-mcp.md)

## 路线图

| 阶段 | 目标 | 状态 |
|---|---|---|
| P0 确定性内核 | DSL、校验器、圈选引擎、合成数据 | ✅ |
| P1 最小 Agent | LangChain4j 接入，自然语言 → 试算端到端跑通，前端控制台 | ✅ |
| P2 平台内核 | 工作流运行时、ToolRegistry、MCP、Trace、Token 账本、HITL | ✅ |
| P3 评测体系 | 黄金集、断言库、LLM-judge、回归报告、CI gate | 下一步 |
| P4 反馈飞轮 | 采纳/修改/拒绝信号、失败归因、数据集沉淀、版本对比 | 规划中 |
| P5 迭代与发布 | 模型路由、缓存、在线 Demo、指标提升曲线 | 规划中 |
| P6 开源发布 | 部署文档、演示视频、迭代博客 | 规划中 |
