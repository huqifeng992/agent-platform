package com.agentplatform.observe;

/** Token 消耗汇总。 */
public record TokenSummary(int totalInputTokens, int totalOutputTokens, int totalCalls) {

    public int totalTokens() {
        return totalInputTokens + totalOutputTokens;
    }

    public static TokenSummary empty() {
        return new TokenSummary(0, 0, 0);
    }

    public TokenSummary plus(TokenUsageEntry entry) {
        return new TokenSummary(totalInputTokens + entry.inputTokens(),
                totalOutputTokens + entry.outputTokens(), totalCalls + 1);
    }
}
