package com.agentplatform.core.model;

import java.util.List;

/**
 * 模型网关：平台对 LLM 的唯一调用入口。
 *
 * <p>抽象出该接口的目的：
 * <ul>
 *   <li>业务编排层不直接依赖 LangChain4j 具体模型实现；</li>
 *   <li>测试可用脚本化实现替代真实模型，保证离线可回归；</li>
 *   <li>后续阶段可在此接入模型路由、缓存、Token 账本（P2/P5）。</li>
 * </ul>
 */
public interface ModelGateway {

    /** 执行一次对话补全；失败时抛出 {@link ModelCallException}。 */
    ModelResponse chat(List<ChatMessage> messages);

    /** 当前网关使用的模型名，用于展示与记录。 */
    String modelName();
}
