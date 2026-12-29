package com.agentplatform.server.web;

import com.agentplatform.observe.TokenSummary;
import com.agentplatform.observe.TokenUsageEntry;

import java.util.List;
import java.util.Map;

/** Token 账本 API 视图。 */
public record LedgerView(
        TokenSummary summary,
        Map<String, TokenSummary> byModel,
        List<TokenUsageEntry> entries
) {
}
