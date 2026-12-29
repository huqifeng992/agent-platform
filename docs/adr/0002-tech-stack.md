# ADR-0002：纯 Java 17 技术栈，LLM 接入选用 LangChain4j

- 状态：已采纳
- 日期：2026-12-29

## 背景

Owner 是 Java 后端工程师，作品目标是通用 Agent 平台方向；主语言保持 Java 可最大化发挥既有优势，同时不排斥成熟的前端与观测生态。

## 决策

| 领域 | 选型 | 说明 |
|---|---|---|
| 语言 / 构建 | Java 17 + Maven 多模块 | 父 POM 统一管理版本与插件 |
| JSON / 测试 | Jackson + JUnit 5 + AssertJ | P0 仅依赖这些 |
| LLM 接入 | **LangChain4j**（P1 起） | Java 原生 LLM 框架，支持 ChatModel、Tool Calling、MCP、RAG、结构化输出 |
| 前端 | Node 构建（P1 起） | 控制台与评测看板需要更丰富的交互 |
| 存储 | PostgreSQL + pgvector（P2 起） | 结构化数据与向量检索共库 |
| 可观测 | OpenTelemetry → Langfuse（P2 起） | 标准协议，Trace 可视化 |
| 部署 | Docker Compose + GitHub Actions（P3/P6 起） | 一键启动、CI 跑回归 |

## 后果

- 正面：P0 内核零框架侵入、启动快、单测毫秒级；P1 仅需新增 `agent-core`/`agent-server` 模块接入 LangChain4j，不改动领域内核。
- 代价：LangChain4j 与 Spring 生态的整合需要自行封装（如 REST/SSE 层）；前端引入 Node 工具链，需要维护最小构建配置。
