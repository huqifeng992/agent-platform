# agent-platform

纯 Java 的 Agent 应用平台：以**营销智能配置（人群圈选 / 活动配置）**为业务外壳，内核是可复用的通用 Agent 平台能力——模型网关、工作流编排、工具协议、护栏、评测、可观测、反馈飞轮。

核心理念：**概率映射 + 确定性执行**。LLM 只负责把自然语言映射为结构化 DSL；校验、试算、执行全部由确定性代码裁决。

## 当前状态

- ✅ **P0 确定性内核**：人群圈选 DSL v1.0、15 个错误码的校验器、圈选引擎、合成数据生成器、CLI 演示、55 个测试
- ✅ **P1 最小 Agent 闭环**：接入 LangChain4j，打通 **自然语言 → DSL → 确定性校验 → 失败回传错误码自修复 → 试算** 端到端链路，含 Spring Boot API 与 Vue 控制台，共 91 个测试

### P1 新增能力

- **`agent-core`**：`ModelGateway` 模型网关抽象；`LangChain4jModelGateway`（OpenAI 兼容协议，可切换 DeepSeek / 通义千问 / OpenAI / Ollama）；`DemoModelGateway` 离线演示网关（无 API Key 也可演示自修复闭环）
- **`agent-app`**：`SegmentAgent` 圈选编排——提示词中的标签目录与 DSL 规范直接由领域内核生成（避免提示词漂移）；最多 `maxAttempts` 次校验反馈自修复；每次尝试记录原始输出、解析错误、校验错误码、token 与耗时
- **`agent-server`**：Spring Boot 3 REST API（`/api/segment/generate`、`/api/tags`、`/api/meta`）、统一异常处理、前端静态资源托管
- **`frontend/`**：Vite + Vue 3 控制台：自然语言输入、示例意图、执行轨迹时间线（展示第 N 次尝试为何失败、如何被修复）、DSL 展示、命中人数/触达截断/Token 统计、命中样本表、标签库

## 快速开始

环境要求：JDK 17+、Maven 3.9+、Node 20+（仅构建前端需要）。

```bash
# 1. 运行全部测试（离线可跑）
mvn test

# 2. 构建前端（产物输出到 agent-server 的静态资源目录，已 gitignore）
cd frontend && npm install && npm run build && cd ..

# 3. 打包并启动服务（离线演示模式，无需 API Key）
mvn -q -DskipTests package
LLM_PROVIDER=fake java -jar agent-server/target/agent-server-0.2.0-SNAPSHOT.jar
# 打开 http://localhost:8080
```

接入真实模型（以 DeepSeek 为例，任意 OpenAI 兼容服务均可）：

```bash
export LLM_API_KEY=sk-xxxx
export LLM_BASE_URL=https://api.deepseek.com/v1
export LLM_MODEL=deepseek-chat
java -jar agent-server/target/agent-server-0.2.0-SNAPSHOT.jar
```

| 服务 | `LLM_BASE_URL` | `LLM_MODEL` 示例 |
|---|---|---|
| DeepSeek | `https://api.deepseek.com/v1` | `deepseek-chat` |
| 通义千问（兼容模式） | `https://dashscope.aliyuncs.com/compatible-mode/v1` | `qwen-plus` / `qwen-turbo` |
| OpenAI | `https://api.openai.com/v1` | `gpt-4o-mini` |
| Ollama（本地） | `http://localhost:11434/v1` | 本地模型名（`LLM_API_KEY` 填任意非空值） |

前端开发模式（热更新，`/api` 自动代理到 8080）：

```bash
# 终端 1：启动后端（fake 或真实模型）
LLM_PROVIDER=fake java -jar agent-server/target/agent-server-0.2.0-SNAPSHOT.jar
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

## API 速览

```bash
curl -s http://localhost:8080/api/meta
curl -s http://localhost:8080/api/tags
curl -s -X POST http://localhost:8080/api/segment/generate \
  -H 'Content-Type: application/json' \
  -d '{"query":"近30天浏览过母婴、还没下单的上海女性，排除近7天领过券的"}'
```

完整字段说明见 [docs/api.md](docs/api.md)。

## 模块规划

| 模块 | 职责 | 状态 |
|---|---|---|
| `domain-marketing` | 合成数据、圈选 DSL、校验器、圈选引擎（业务外壳的确定性内核） | ✅ P0 |
| `agent-core` | 模型网关抽象、LangChain4j 接入、离线演示网关 | ✅ P1 |
| `agent-app` | 圈选 Agent 编排：提示词、校验反馈自修复循环 | ✅ P1 |
| `agent-server` | REST API + 前端静态资源托管 | ✅ P1 |
| `agent-tools` | 工具注册中心、Schema、读写分级、MCP 客户端/服务端 | 规划中（P2） |
| `agent-guard` | 通用护栏：结构化输出、策略校验 | 规划中（P2） |
| `agent-eval` | 评测框架：黄金集、确定性断言、LLM-as-judge、回归对比、CI gate | 规划中（P3） |
| `agent-observe` | Trace、Token 账本、指标 | 规划中（P2） |
| `agent-feedback` | 反馈采集、diff、失败归因、数据集沉淀 | 规划中（P4） |

## 技术栈

- **已使用**：Java 17、Maven 多模块、Jackson、LangChain4j 1.25.1、Spring Boot 3.5、JUnit 5、AssertJ、Vite + Vue 3
- **后续阶段**：MCP、PostgreSQL + pgvector、OpenTelemetry → Langfuse、Docker Compose

## 文档

- [PRD](docs/PRD.md) — 业务背景、核心流程、范围与指标
- [圈选 DSL 规范](docs/segment-dsl-spec.md) — 字段、操作符矩阵、校验规则与错误码
- [API 文档](docs/api.md) — P1 REST API 字段说明
- [ADR-0001 确定性内核优先](docs/adr/0001-deterministic-core-first.md)
- [ADR-0002 技术栈选型](docs/adr/0002-tech-stack.md)
- [ADR-0003 校验反馈自修复闭环与模型网关](docs/adr/0003-validation-feedback-repair-loop.md)

## 路线图

| 阶段 | 目标 | 状态 |
|---|---|---|
| P0 确定性内核 | DSL、校验器、圈选引擎、合成数据 | ✅ |
| P1 最小 Agent | LangChain4j 接入，自然语言 → 试算端到端跑通，前端控制台 | ✅ |
| P2 平台内核 | 工作流运行时、ToolRegistry、MCP、Trace、Token 账本、HITL | 下一步 |
| P3 评测体系 | 黄金集、断言库、LLM-judge、回归报告、CI gate | 规划中 |
| P4 反馈飞轮 | 采纳/修改/拒绝信号、失败归因、数据集沉淀、版本对比 | 规划中 |
| P5 迭代与发布 | 模型路由、缓存、在线 Demo、指标提升曲线 | 规划中 |
| P6 开源发布 | 部署文档、演示视频、迭代博客 | 规划中 |
