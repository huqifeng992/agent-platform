# agent-platform

纯 Java 的 Agent 应用平台：以**营销智能配置（人群圈选 / 活动配置）**为业务外壳，内核是可复用的通用 Agent 平台能力——工作流编排、工具协议、护栏、评测、可观测、反馈飞轮。

核心理念：**概率映射 + 确定性执行**。LLM 只负责把自然语言映射为结构化 DSL；校验、试算、执行全部由确定性代码裁决。

## 当前状态：P0 已完成 ✅

P0 阶段交付**不依赖任何 LLM 的确定性内核**，后续所有 Agent 能力都构建在它之上：

- 人群圈选 DSL（JSON，版本 1.0）与解析器
- 确定性校验器：15 个错误码，覆盖结构、标签、操作符、取值、预算上限
- 圈选执行引擎：AND/OR 组合、excludes 排除、`maxReach` 触达截断、命中样本
- 合成数据生成器：14 个标签、按 seed 确定性生成用户，可复现、可开源
- CLI 演示 + 55 个单元测试

## 快速开始

环境要求：JDK 17+、Maven 3.9+。

```bash
# 运行全部测试
mvn test

# 运行 P0 确定性内核演示（默认生成 50000 个合成用户，可传入数量）
mvn -q -pl domain-marketing compile exec:java
mvn -q -pl domain-marketing compile exec:java -Dexec.args="5000"
```

演示输出包含三段：合法圈选意图试算、非法 DSL 被校验器拦截（5 类错误）、触达人数超过 `maxReach` 被预算护栏截断。

## 模块规划

| 模块 | 职责 | 状态 |
|---|---|---|
| `domain-marketing` | 合成数据、圈选 DSL、校验器、圈选引擎、模拟投放（业务外壳的确定性内核） | ✅ P0 |
| `agent-core` | 工作流运行时：节点编排、状态机、上下文组装、HITL 中断恢复 | 规划中（P1/P2） |
| `agent-tools` | 工具注册中心、Schema、读写分级、MCP 客户端/服务端 | 规划中（P2） |
| `agent-guard` | 通用护栏：结构化输出、策略校验 | 规划中（从领域校验器抽象） |
| `agent-eval` | 评测框架：黄金集、确定性断言、LLM-as-judge、回归对比、CI gate | 规划中（P3） |
| `agent-observe` | Trace、Token 账本、指标 | 规划中（P2） |
| `agent-feedback` | 反馈采集、diff、失败归因、数据集沉淀 | 规划中（P4） |
| `agent-server` | REST/SSE API + 控制台（前端 Node 构建） | 规划中（P1） |

## 技术栈

- **已使用**：Java 17、Maven 多模块、Jackson、JUnit 5、AssertJ
- **后续阶段**：LangChain4j（LLM / Tool Calling / MCP）、Node 前端、PostgreSQL + pgvector、OpenTelemetry → Langfuse、Docker Compose

## 文档

- [PRD](docs/PRD.md) — 业务背景、核心流程、范围与指标
- [圈选 DSL 规范](docs/segment-dsl-spec.md) — 字段、操作符矩阵、校验规则与错误码
- [ADR-0001 确定性内核优先](docs/adr/0001-deterministic-core-first.md)
- [ADR-0002 技术栈选型](docs/adr/0002-tech-stack.md)

## 路线图

| 阶段 | 目标 |
|---|---|
| P0 确定性内核 | DSL、校验器、圈选引擎、合成数据 ✅ |
| P1 最小 Agent | LangChain4j 接入，自然语言 → 试算端到端跑通 |
| P2 平台内核 | 工作流运行时、ToolRegistry、MCP、Trace、Token 账本、HITL |
| P3 评测体系 | 黄金集、断言库、LLM-judge、回归报告、CI gate |
| P4 反馈飞轮 | 采纳/修改/拒绝信号、失败归因、数据集沉淀、版本对比 |
| P5 迭代与发布 | 模型路由、缓存、在线 Demo、指标提升曲线 |
| P6 开源发布 | 部署文档、演示视频、迭代博客 |
