package com.agentplatform.app.segment;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class JsonOutputExtractorTest {

    private static final String JSON = "{\"version\":\"1.0\",\"logic\":\"AND\",\"conditions\":[]}";

    @Test
    void returnsPlainJsonAsIs() {
        assertThat(JsonOutputExtractor.extract("  " + JSON + "\n")).isEqualTo(JSON);
    }

    @Test
    void stripsMarkdownCodeFence() {
        String fenced = "```json\n" + JSON + "\n```";
        assertThat(JsonOutputExtractor.extract(fenced)).isEqualTo(JSON);

        String plainFence = "```\n" + JSON + "\n```";
        assertThat(JsonOutputExtractor.extract(plainFence)).isEqualTo(JSON);
    }

    @Test
    void extractsJsonSurroundedByProse() {
        String withProse = "好的，转换结果如下：\n" + JSON + "\n希望有帮助！";
        assertThat(JsonOutputExtractor.extract(withProse)).isEqualTo(JSON);
    }

    @Test
    void handlesFenceWithLeadingProse() {
        String withProse = "结果：\n```json\n" + JSON + "\n```";
        assertThat(JsonOutputExtractor.extract(withProse)).isEqualTo(JSON);
    }

    @Test
    void returnsTrimmedTextWhenNoJsonPresent() {
        assertThat(JsonOutputExtractor.extract("  抱歉，我无法理解这个需求  ")).isEqualTo("抱歉，我无法理解这个需求");
        assertThat(JsonOutputExtractor.extract(null)).isEmpty();
        assertThat(JsonOutputExtractor.extract("   ")).isEmpty();
    }
}
