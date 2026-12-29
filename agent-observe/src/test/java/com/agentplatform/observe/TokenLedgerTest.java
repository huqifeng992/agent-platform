package com.agentplatform.observe;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class TokenLedgerTest {

    @Test
    void summarizesGloballyPerModelAndPerRun() {
        TokenLedger ledger = new TokenLedger();
        ledger.record(new TokenUsageEntry("run-1", "generate_dsl", "deepseek-chat", 100, 50, 1L));
        ledger.record(new TokenUsageEntry("run-1", "generate_dsl", "deepseek-chat", 120, 40, 2L));
        ledger.record(new TokenUsageEntry("run-2", "generate_dsl", "qwen-plus", 80, 20, 3L));

        TokenSummary global = ledger.summary();
        assertThat(global.totalInputTokens()).isEqualTo(300);
        assertThat(global.totalOutputTokens()).isEqualTo(110);
        assertThat(global.totalCalls()).isEqualTo(3);
        assertThat(global.totalTokens()).isEqualTo(410);

        assertThat(ledger.summaryByRun("run-1")).isEqualTo(new TokenSummary(220, 90, 2));
        assertThat(ledger.summaryByRun("run-unknown")).isEqualTo(TokenSummary.empty());
        assertThat(ledger.entriesByRun("run-1")).hasSize(2);

        Map<String, TokenSummary> byModel = ledger.summaryByModel();
        assertThat(byModel).containsOnlyKeys("deepseek-chat", "qwen-plus");
        assertThat(byModel.get("deepseek-chat")).isEqualTo(new TokenSummary(220, 90, 2));
        assertThat(byModel.get("qwen-plus")).isEqualTo(new TokenSummary(80, 20, 1));
    }

    @Test
    void entriesSnapshotIsImmutable() {
        TokenLedger ledger = new TokenLedger();
        ledger.record(new TokenUsageEntry("run-1", "n", "m", 1, 2, 0L));

        assertThat(ledger.entries()).hasSize(1);
        assertThat(ledger.entries()).isUnmodifiable();
    }
}
