package com.agentplatform.app.segment;

/**
 * 从模型原始输出中提取 JSON 对象文本：兼容 markdown 代码块与前后解释性文字。
 * 只做文本提取，不做语法解析；找不到 JSON 时原样返回，由解析器给出结构化错误。
 */
public final class JsonOutputExtractor {

    private JsonOutputExtractor() {
    }

    public static String extract(String rawOutput) {
        if (rawOutput == null) {
            return "";
        }
        String text = rawOutput.trim();
        if (text.startsWith("```")) {
            int firstNewline = text.indexOf('\n');
            if (firstNewline > 0) {
                text = text.substring(firstNewline + 1);
            }
            int closingFence = text.lastIndexOf("```");
            if (closingFence >= 0) {
                text = text.substring(0, closingFence);
            }
            text = text.trim();
        }
        if (text.startsWith("{") && text.endsWith("}")) {
            return text;
        }
        int start = text.indexOf('{');
        int end = text.lastIndexOf('}');
        if (start >= 0 && end > start) {
            return text.substring(start, end + 1);
        }
        return text;
    }
}
