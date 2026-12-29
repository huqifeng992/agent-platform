package com.agentplatform.observe;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArrayList;

/** 进程内 Token 账本：记录每次模型调用消耗，并按全局/模型/运行维度汇总。 */
public final class TokenLedger {

    private final List<TokenUsageEntry> entries = new CopyOnWriteArrayList<>();

    public void record(TokenUsageEntry entry) {
        entries.add(Objects.requireNonNull(entry, "entry"));
    }

    public List<TokenUsageEntry> entries() {
        return List.copyOf(entries);
    }

    public List<TokenUsageEntry> entriesByRun(String runId) {
        return entries.stream().filter(e -> Objects.equals(runId, e.runId())).toList();
    }

    public TokenSummary summary() {
        TokenSummary summary = TokenSummary.empty();
        for (TokenUsageEntry entry : entries) {
            summary = summary.plus(entry);
        }
        return summary;
    }

    public TokenSummary summaryByRun(String runId) {
        TokenSummary summary = TokenSummary.empty();
        for (TokenUsageEntry entry : entries) {
            if (Objects.equals(runId, entry.runId())) {
                summary = summary.plus(entry);
            }
        }
        return summary;
    }

    public Map<String, TokenSummary> summaryByModel() {
        Map<String, TokenSummary> byModel = new TreeMap<>();
        for (TokenUsageEntry entry : entries) {
            byModel.merge(entry.model() == null ? "unknown" : entry.model(), TokenSummary.empty().plus(entry),
                    (a, b) -> new TokenSummary(
                            a.totalInputTokens() + b.totalInputTokens(),
                            a.totalOutputTokens() + b.totalOutputTokens(),
                            a.totalCalls() + b.totalCalls()));
        }
        return new LinkedHashMap<>(byModel);
    }
}
