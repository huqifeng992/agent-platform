package com.agentplatform.app.segment;

import com.agentplatform.core.model.ChatMessage;
import com.agentplatform.core.model.ModelCallException;
import com.agentplatform.core.model.ModelGateway;
import com.agentplatform.core.model.ModelResponse;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/** 测试用脚本化网关：按顺序返回预设响应或抛出预设异常，并记录每次收到的消息。 */
public final class ScriptedModelGateway implements ModelGateway {

    private final Deque<Object> script = new ArrayDeque<>();
    private final List<List<ChatMessage>> calls = new ArrayList<>();

    public ScriptedModelGateway thenRespond(String content) {
        script.add(content);
        return this;
    }

    public ScriptedModelGateway thenFail(String message) {
        script.add(new ModelCallException(message, null));
        return this;
    }

    @Override
    public ModelResponse chat(List<ChatMessage> messages) {
        calls.add(List.copyOf(messages));
        Object next = script.poll();
        if (next == null) {
            throw new IllegalStateException("ScriptedModelGateway: 脚本已耗尽");
        }
        if (next instanceof ModelCallException e) {
            throw e;
        }
        String content = (String) next;
        return new ModelResponse(content, 100, 50, "scripted-model", 12L);
    }

    @Override
    public String modelName() {
        return "scripted-model";
    }

    public List<List<ChatMessage>> calls() {
        return calls;
    }
}
