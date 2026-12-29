package com.agentplatform.app.segment;

import com.agentplatform.core.model.ChatMessage;
import com.agentplatform.core.model.ModelCallException;
import com.agentplatform.core.model.ModelGateway;
import com.agentplatform.core.model.ModelResponse;
import com.agentplatform.marketing.data.SyntheticUser;
import com.agentplatform.marketing.dsl.DslParseException;
import com.agentplatform.marketing.dsl.SegmentDsl;
import com.agentplatform.marketing.dsl.SegmentDslParser;
import com.agentplatform.marketing.engine.SegmentEngine;
import com.agentplatform.marketing.engine.SegmentEstimate;
import com.agentplatform.marketing.guard.SegmentValidator;
import com.agentplatform.marketing.guard.ValidationError;
import com.agentplatform.marketing.guard.ValidationResult;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 人群圈选 Agent：自然语言 → DSL → 确定性校验 → 失败回传错误码自修复 → 试算。
 *
 * <p>执行循环：
 * <ol>
 *   <li>首轮发送 system（标签目录 + DSL 规范）与 user 需求；</li>
 *   <li>解析输出并走 {@link SegmentValidator} 校验；</li>
 *   <li>通过则调用 {@link SegmentEngine} 试算并返回；</li>
 *   <li>失败则把上一次输出与结构化错误（解析错误或校验错误码）追加进上下文，让模型修复，最多 {@code maxAttempts} 次。</li>
 * </ol>
 */
public final class SegmentAgent {

    private final ModelGateway modelGateway;
    private final SegmentValidator validator;
    private final SegmentEngine engine;
    private final List<SyntheticUser> dataset;
    private final SegmentPromptBuilder promptBuilder;
    private final int maxAttempts;
    private final int sampleSize;

    public SegmentAgent(ModelGateway modelGateway, SegmentValidator validator, SegmentEngine engine,
                        List<SyntheticUser> dataset, SegmentPromptBuilder promptBuilder,
                        int maxAttempts, int sampleSize) {
        this.modelGateway = Objects.requireNonNull(modelGateway, "modelGateway");
        this.validator = Objects.requireNonNull(validator, "validator");
        this.engine = Objects.requireNonNull(engine, "engine");
        this.dataset = List.copyOf(Objects.requireNonNull(dataset, "dataset"));
        this.promptBuilder = Objects.requireNonNull(promptBuilder, "promptBuilder");
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("maxAttempts 必须 >= 1: " + maxAttempts);
        }
        if (sampleSize < 0) {
            throw new IllegalArgumentException("sampleSize 不能为负数: " + sampleSize);
        }
        this.maxAttempts = maxAttempts;
        this.sampleSize = sampleSize;
    }

    public static SegmentAgent create(ModelGateway modelGateway, List<SyntheticUser> dataset,
                                      int maxAttempts, int sampleSize) {
        SegmentValidator validator = new SegmentValidator();
        return new SegmentAgent(modelGateway, validator, new SegmentEngine(validator), dataset,
                new SegmentPromptBuilder(), maxAttempts, sampleSize);
    }

    public SegmentAgentResult generate(String query) {
        if (query == null || query.isBlank()) {
            throw new IllegalArgumentException("query 不能为空");
        }
        List<ChatMessage> messages = new ArrayList<>();
        messages.add(ChatMessage.system(promptBuilder.systemPrompt()));
        messages.add(ChatMessage.user(promptBuilder.firstUserMessage(query)));

        List<SegmentAttempt> attempts = new ArrayList<>();
        int totalInputTokens = 0;
        int totalOutputTokens = 0;
        long startNanos = System.nanoTime();

        for (int attemptNo = 1; attemptNo <= maxAttempts; attemptNo++) {
            ModelResponse response;
            try {
                response = modelGateway.chat(List.copyOf(messages));
            } catch (ModelCallException e) {
                return failure(query, FailureReason.MODEL_ERROR, e.getMessage(), attempts, null,
                        totalInputTokens, totalOutputTokens, elapsedMs(startNanos));
            }

            totalInputTokens += response.inputTokens();
            totalOutputTokens += response.outputTokens();

            String rawOutput = response.content();
            String extractedJson = JsonOutputExtractor.extract(rawOutput);

            String parseError = null;
            SegmentDsl dsl = null;
            ValidationResult validation = null;
            try {
                dsl = SegmentDslParser.parse(extractedJson);
                validation = validator.validate(dsl);
            } catch (DslParseException e) {
                parseError = e.getMessage();
            }

            boolean valid = parseError == null && validation.valid();
            List<ValidationError> errors = parseError == null ? validation.errors() : List.of();
            attempts.add(new SegmentAttempt(attemptNo, rawOutput, extractedJson, parseError, errors, valid,
                    response.inputTokens(), response.outputTokens(), response.latencyMs()));

            if (valid) {
                SegmentEstimate estimate = engine.estimate(dsl, dataset, sampleSize);
                return new SegmentAgentResult(true, query, modelGateway.modelName(), dsl,
                        FailureReason.NONE, null, attempts, estimate,
                        totalInputTokens, totalOutputTokens, elapsedMs(startNanos));
            }

            if (attemptNo < maxAttempts) {
                messages.add(ChatMessage.assistant(rawOutput));
                messages.add(ChatMessage.user(promptBuilder.repairMessage(parseError, errors)));
            }
        }

        SegmentAttempt last = attempts.get(attempts.size() - 1);
        if (last.parseError() != null) {
            return failure(query, FailureReason.PARSE_ERROR,
                    "达到最大尝试次数 " + maxAttempts + "，输出仍无法解析为合法 DSL: " + last.parseError(),
                    attempts, null, totalInputTokens, totalOutputTokens, elapsedMs(startNanos));
        }
        return failure(query, FailureReason.VALIDATION_FAILED,
                "达到最大尝试次数 " + maxAttempts + "，DSL 仍未通过校验（" + last.validationErrors().size() + " 个错误）",
                attempts, null, totalInputTokens, totalOutputTokens, elapsedMs(startNanos));
    }

    private SegmentAgentResult failure(String query, FailureReason reason, String errorMessage,
                                       List<SegmentAttempt> attempts, SegmentDsl dsl,
                                       int totalInputTokens, int totalOutputTokens, long totalLatencyMs) {
        return new SegmentAgentResult(false, query, modelGateway.modelName(), dsl, reason, errorMessage,
                attempts, null, totalInputTokens, totalOutputTokens, totalLatencyMs);
    }

    private static long elapsedMs(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000;
    }
}
