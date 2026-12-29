package com.agentplatform.marketing.engine;

import com.agentplatform.marketing.data.SyntheticUser;
import com.agentplatform.marketing.dsl.Condition;
import com.agentplatform.marketing.dsl.LogicOp;
import com.agentplatform.marketing.dsl.SegmentDsl;
import com.agentplatform.marketing.guard.SegmentValidationException;
import com.agentplatform.marketing.guard.SegmentValidator;
import com.agentplatform.marketing.guard.ValidationResult;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 圈选执行引擎：对合成用户集合做确定性求值，产出命中人数与样本。
 * 执行前强制走一遍校验器，作为“校验失败不得执行”的兜底。
 */
public final class SegmentEngine {

    private static final int DEFAULT_SAMPLE_SIZE = 5;

    private final SegmentValidator validator;

    public SegmentEngine() {
        this(new SegmentValidator());
    }

    public SegmentEngine(SegmentValidator validator) {
        this.validator = Objects.requireNonNull(validator, "validator");
    }

    public SegmentEstimate estimate(SegmentDsl dsl, List<SyntheticUser> users) {
        return estimate(dsl, users, DEFAULT_SAMPLE_SIZE);
    }

    public SegmentEstimate estimate(SegmentDsl dsl, List<SyntheticUser> users, int sampleSize) {
        Objects.requireNonNull(users, "users");
        if (sampleSize < 0) {
            throw new IllegalArgumentException("sampleSize 不能为负数: " + sampleSize);
        }
        ValidationResult validation = validator.validate(dsl);
        if (!validation.valid()) {
            throw new SegmentValidationException(validation.errors());
        }

        int matched = 0;
        List<SyntheticUser> sample = new ArrayList<>(Math.min(sampleSize, 16));
        for (SyntheticUser user : users) {
            Map<String, Object> attributes = user.attributes();
            if (matches(dsl, attributes)) {
                matched++;
                if (sample.size() < sampleSize) {
                    sample.add(user);
                }
            }
        }

        Integer maxReach = dsl.maxReach();
        int reach = maxReach == null ? matched : Math.min(matched, maxReach);
        boolean capped = maxReach != null && matched > maxReach;
        return new SegmentEstimate(users.size(), matched, reach, capped, sample);
    }

    private boolean matches(SegmentDsl dsl, Map<String, Object> attributes) {
        boolean included = combine(dsl.logic(), dsl.conditions(), attributes);
        if (!included) {
            return false;
        }
        if (dsl.excludes() != null) {
            // excludes 中任意一条命中即排除
            for (Condition exclude : dsl.excludes()) {
                if (ConditionEvaluator.evaluate(exclude, attributes)) {
                    return false;
                }
            }
        }
        return true;
    }

    private boolean combine(LogicOp logic, List<Condition> conditions, Map<String, Object> attributes) {
        if (logic == LogicOp.AND) {
            for (Condition condition : conditions) {
                if (!ConditionEvaluator.evaluate(condition, attributes)) {
                    return false;
                }
            }
            return true;
        }
        for (Condition condition : conditions) {
            if (ConditionEvaluator.evaluate(condition, attributes)) {
                return true;
            }
        }
        return false;
    }
}
