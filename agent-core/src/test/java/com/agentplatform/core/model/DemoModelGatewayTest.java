package com.agentplatform.core.model;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class DemoModelGatewayTest {

    private final DemoModelGateway gateway = new DemoModelGateway();

    @Test
    void maternalQueryNeedsRepairAfterFirstAttempt() {
        List<ChatMessage> firstTurn = List.of(
                ChatMessage.system("sys"),
                ChatMessage.user("近30天浏览过母婴、还没下单的上海女性，排除近7天领过券的"));

        ModelResponse first = gateway.chat(firstTurn);
        ModelResponse repaired = gateway.chat(List.of(
                ChatMessage.system("sys"),
                ChatMessage.user("近30天浏览过母婴、还没下单的上海女性，排除近7天领过券的"),
                ChatMessage.assistant(first.content()),
                ChatMessage.user("校验失败，请修正")));

        assertThat(first.content()).contains("\"value\": \"女\"");
        assertThat(repaired.content()).contains("\"value\": \"F\"");
        assertThat(repaired.content()).doesNotContain("\"value\": \"女\"");
    }

    @Test
    void routesOtherQueriesToCannedSegments() {
        assertThat(gateway.chat(List.of(ChatMessage.user("非退订的银卡及以上女性会员，上限500"))).content())
                .contains("user.member_level").contains("\"maxReach\": 500");
        assertThat(gateway.chat(List.of(ChatMessage.user("高积分且安装了 App 的用户"))).content())
                .contains("loyalty.points").contains("\"value\": true");
        assertThat(gateway.chat(List.of(ChatMessage.user("25到40岁的女性用户"))).content())
                .contains("BETWEEN");
    }

    @Test
    void reportsDemoModelName() {
        assertThat(gateway.modelName()).isEqualTo("demo-scripted");
    }
}
