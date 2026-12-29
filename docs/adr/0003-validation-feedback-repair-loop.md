# ADR-0003：校验反馈自修复闭环与模型网关抽象

- 状态：已采纳
- 日期：2026-12-29

## 背景

P1 需要把 LangChain4j 接入 P0 的确定性内核，完成"自然语言 → DSL → 试算"。LLM 输出具有非确定性：常见问题包括 markdown 代码块包裹、字段结构错误、使用不存在的标签、枚举值写成中文（如 `gender = "女"`）、操作符与类型不匹配等。直接失败或盲目重试都不理想：前者浪费一次本可修复的生成，后者没有把确定性校验的知识回传给模型。

## 决策

1. **有界自修复循环（`SegmentAgent`）**
   - 第 1 次：system prompt（标签目录 + DSL 规范 + 输出约束）+ user 需求；
   - 用 `JsonOutputExtractor` 兼容 markdown 围栏与前后解释文字，再用 `SegmentDslParser` + `SegmentValidator` 校验；
   - 失败时：把上一次原始输出作为 assistant 消息、把解析错误或结构化校验错误（错误码 + 路径 + 说明）作为 user 消息追加进上下文，让模型针对性修复；
   - 最多 `maxAttempts` 次（默认 3，可配置）；成功则立即试算，超限则返回结构化失败原因。
2. **尝试记录作为可观测与评测的最小单元**：每次尝试记录原始输出、提取结果、解析错误、校验错误码、token、耗时；结果汇总失败分类 `NONE / MODEL_ERROR / PARSE_ERROR / VALIDATION_FAILED`，为 P3 评测与 P4 失败归因提供数据基础。
3. **提示词与代码同源**：`SegmentPromptBuilder` 的标签目录、取值约束直接由 `TagCatalog` 生成，敏感标签（`queryable=false`）不会出现在提示词中，避免提示词与内核漂移。
4. **模型网关抽象（`ModelGateway`）**：业务编排层只依赖平台内的 `ChatMessage / ModelResponse`，不直接依赖 LangChain4j 类型；`LangChain4jModelGateway` 走 OpenAI 兼容协议（DeepSeek / Qwen / OpenAI / Ollama 可配置切换），`DemoModelGateway` 提供无需 API Key 的离线演示/联调能力。
5. **模型调用失败不重试循环**：网络/鉴权/限流由 LangChain4j 内部 `maxRetries` 处理，编排层捕获为 `MODEL_ERROR` 并返回结构化结果，不透传 500。

## 后果

- 正面：常见映射错误（如中英文枚举不一致）可通过反馈在 1 次内自修复，过程在 UI 执行轨迹中完整可见；离线与 CI 下用脚本化网关/Demo 网关即可回归完整链路；模型/协议切换成本被网关隔离。
- 代价：自修复会增加 token 与延迟；依赖模型对结构化反馈的遵循能力（DeepSeek/Qwen 等 OpenAI 兼容模型表现良好）；当前每轮对话都携带完整历史，后续 P2 可在观测数据基础上做上下文裁剪与缓存。
