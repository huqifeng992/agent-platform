package com.agentplatform.marketing.guard;

import com.agentplatform.marketing.dsl.Condition;
import com.agentplatform.marketing.dsl.Operator;
import com.agentplatform.marketing.dsl.SegmentDsl;
import com.agentplatform.marketing.tag.TagCatalog;
import com.agentplatform.marketing.tag.TagDefinition;
import com.agentplatform.marketing.tag.TagType;
import com.fasterxml.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * 人群圈选 DSL 的确定性校验器。
 *
 * <p>校验分三层：版本与结构 → 标签合法性（存在、可圈选、不重复）→ 操作符与取值合法性。
 * 所有错误一次性收集返回，便于把结构化错误回传给模型或人工修正。
 */
public final class SegmentValidator {

    public static final String SUPPORTED_VERSION = "1.0";

    private static final Map<TagType, Set<Operator>> ALLOWED_OPERATORS = buildOperatorMatrix();

    private final GuardPolicy policy;

    public SegmentValidator() {
        this(GuardPolicy.defaults());
    }

    public SegmentValidator(GuardPolicy policy) {
        this.policy = Objects.requireNonNull(policy, "policy");
    }

    private static Map<TagType, Set<Operator>> buildOperatorMatrix() {
        Map<TagType, Set<Operator>> matrix = new EnumMap<>(TagType.class);
        matrix.put(TagType.ENUM, EnumSet.of(Operator.EQ, Operator.NEQ, Operator.IN, Operator.NOT_IN));
        matrix.put(TagType.NUMBER, EnumSet.of(
                Operator.EQ, Operator.NEQ, Operator.GT, Operator.GTE, Operator.LT, Operator.LTE, Operator.BETWEEN));
        matrix.put(TagType.BOOLEAN, EnumSet.of(Operator.EQ, Operator.NEQ));
        matrix.put(TagType.STRING_SET, EnumSet.of(Operator.CONTAINS, Operator.NOT_CONTAINS));
        return matrix;
    }

    public ValidationResult validate(SegmentDsl dsl) {
        List<ValidationError> errors = new ArrayList<>();
        if (dsl == null) {
            errors.add(new ValidationError(ValidationErrorCode.INVALID_DSL, "root", "DSL 不能为空"));
            return ValidationResult.of(errors);
        }

        if (!SUPPORTED_VERSION.equals(dsl.version())) {
            errors.add(new ValidationError(ValidationErrorCode.INVALID_VERSION, "version",
                    "不支持的 DSL 版本: " + dsl.version() + "，当前仅支持 " + SUPPORTED_VERSION));
        }
        if (dsl.logic() == null) {
            errors.add(new ValidationError(ValidationErrorCode.INVALID_LOGIC, "logic",
                    "logic 不能为空，允许值: AND / OR"));
        }

        List<Condition> conditions = dsl.conditions();
        List<Condition> excludes = dsl.excludes() == null ? List.of() : dsl.excludes();

        if (conditions == null || conditions.isEmpty()) {
            errors.add(new ValidationError(ValidationErrorCode.EMPTY_CONDITIONS, "conditions",
                    "至少需要一个圈选条件"));
            conditions = List.of();
        }
        int totalConditions = conditions.size() + excludes.size();
        if (totalConditions > policy.maxConditions()) {
            errors.add(new ValidationError(ValidationErrorCode.TOO_MANY_CONDITIONS, "conditions",
                    "条件总数 " + totalConditions + " 超过上限 " + policy.maxConditions()));
        }

        validateMaxReach(dsl.maxReach(), errors);

        Set<String> seenTags = new HashSet<>();
        validateConditions(conditions, "conditions", seenTags, errors);
        validateConditions(excludes, "excludes", seenTags, errors);

        return ValidationResult.of(errors);
    }

    private void validateMaxReach(Integer maxReach, List<ValidationError> errors) {
        if (maxReach == null) {
            return;
        }
        if (maxReach <= 0) {
            errors.add(new ValidationError(ValidationErrorCode.INVALID_MAX_REACH, "maxReach",
                    "maxReach 必须为正整数，实际为 " + maxReach));
        } else if (maxReach > policy.maxReachCap()) {
            errors.add(new ValidationError(ValidationErrorCode.MAX_REACH_EXCEEDED, "maxReach",
                    "maxReach " + maxReach + " 超过系统上限 " + policy.maxReachCap()));
        }
    }

    private void validateConditions(List<Condition> conditions, String block, Set<String> seenTags,
                                    List<ValidationError> errors) {
        for (int i = 0; i < conditions.size(); i++) {
            Condition condition = conditions.get(i);
            String path = block + "[" + i + "]";
            if (condition == null) {
                errors.add(new ValidationError(ValidationErrorCode.INVALID_CONDITION, path, "条件不能为空"));
                continue;
            }
            String tagName = condition.tag();
            if (tagName == null || tagName.isBlank()) {
                errors.add(new ValidationError(ValidationErrorCode.UNKNOWN_TAG, path + ".tag", "标签名不能为空"));
                continue;
            }
            Optional<TagDefinition> tagOpt = TagCatalog.find(tagName);
            if (tagOpt.isEmpty()) {
                errors.add(new ValidationError(ValidationErrorCode.UNKNOWN_TAG, path + ".tag",
                        "标签不存在: " + tagName));
                continue;
            }
            TagDefinition tag = tagOpt.get();
            if (!tag.queryable()) {
                errors.add(new ValidationError(ValidationErrorCode.TAG_NOT_QUERYABLE, path + ".tag",
                        "标签不可用于营销圈选: " + tagName));
                continue;
            }
            if (!seenTags.add(tagName)) {
                errors.add(new ValidationError(ValidationErrorCode.DUPLICATE_TAG, path + ".tag",
                        "标签重复出现: " + tagName));
                continue;
            }
            if (condition.op() == null) {
                errors.add(new ValidationError(ValidationErrorCode.INVALID_OPERATOR, path + ".op",
                        "操作符不能为空"));
                continue;
            }
            Set<Operator> allowed = ALLOWED_OPERATORS.get(tag.type());
            if (!allowed.contains(condition.op())) {
                errors.add(new ValidationError(ValidationErrorCode.INVALID_OPERATOR, path + ".op",
                        "标签 " + tagName + "(" + tag.type() + ") 不支持操作符 " + condition.op()
                                + "，允许: " + allowed));
                continue;
            }
            validateValue(tag, condition.op(), condition.value(), path + ".value", errors);
        }
    }

    private void validateValue(TagDefinition tag, Operator op, JsonNode value, String path,
                               List<ValidationError> errors) {
        switch (tag.type()) {
            case ENUM -> validateEnumValue(tag, op, value, path, errors);
            case NUMBER -> validateNumberValue(tag, op, value, path, errors);
            case BOOLEAN -> validateBooleanValue(value, path, errors);
            case STRING_SET -> validateStringSetValue(tag, value, path, errors);
        }
    }

    private void validateEnumValue(TagDefinition tag, Operator op, JsonNode value, String path,
                                   List<ValidationError> errors) {
        boolean multi = op == Operator.IN || op == Operator.NOT_IN;
        if (!multi) {
            if (value == null || value.isNull()) {
                errors.add(new ValidationError(ValidationErrorCode.INVALID_VALUE, path, "取值不能为空"));
                return;
            }
            if (!value.isTextual()) {
                errors.add(new ValidationError(ValidationErrorCode.INVALID_VALUE, path,
                        "枚举取值应为字符串，实际为 " + value.getNodeType()));
                return;
            }
            if (!tag.allowedValues().contains(value.asText())) {
                errors.add(new ValidationError(ValidationErrorCode.VALUE_NOT_ALLOWED, path,
                        "取值 [" + value.asText() + "] 不在允许枚举内: " + tag.allowedValues()));
            }
            return;
        }
        if (value == null || !value.isArray() || value.isEmpty()) {
            errors.add(new ValidationError(ValidationErrorCode.INVALID_VALUE, path,
                    op + " 取值应为非空字符串数组"));
            return;
        }
        for (int i = 0; i < value.size(); i++) {
            JsonNode item = value.get(i);
            String itemPath = path + "[" + i + "]";
            if (item == null || !item.isTextual()) {
                errors.add(new ValidationError(ValidationErrorCode.INVALID_VALUE, itemPath,
                        "数组元素应为字符串"));
            } else if (!tag.allowedValues().contains(item.asText())) {
                errors.add(new ValidationError(ValidationErrorCode.VALUE_NOT_ALLOWED, itemPath,
                        "取值 [" + item.asText() + "] 不在允许枚举内: " + tag.allowedValues()));
            }
        }
    }

    private void validateNumberValue(TagDefinition tag, Operator op, JsonNode value, String path,
                                     List<ValidationError> errors) {
        if (op == Operator.BETWEEN) {
            if (value == null || !value.isArray() || value.size() != 2
                    || !value.get(0).isNumber() || !value.get(1).isNumber()) {
                errors.add(new ValidationError(ValidationErrorCode.INVALID_VALUE, path,
                        "BETWEEN 取值应为 [最小值, 最大值] 两个数字"));
                return;
            }
            BigDecimal low = value.get(0).decimalValue();
            BigDecimal high = value.get(1).decimalValue();
            if (low.compareTo(high) > 0) {
                errors.add(new ValidationError(ValidationErrorCode.INVALID_VALUE, path,
                        "BETWEEN 区间下限不能大于上限: [" + low + ", " + high + "]"));
            }
            checkNumberRange(tag, low, path + "[0]", errors);
            checkNumberRange(tag, high, path + "[1]", errors);
            return;
        }
        if (value == null || !value.isNumber()) {
            errors.add(new ValidationError(ValidationErrorCode.INVALID_VALUE, path,
                    "数值标签取值应为数字，实际为 " + (value == null ? "null" : value.getNodeType())));
            return;
        }
        checkNumberRange(tag, value.decimalValue(), path, errors);
    }

    private void checkNumberRange(TagDefinition tag, BigDecimal value, String path, List<ValidationError> errors) {
        if (tag.min() != null && value.compareTo(BigDecimal.valueOf(tag.min())) < 0) {
            errors.add(new ValidationError(ValidationErrorCode.NUMBER_OUT_OF_RANGE, path,
                    "取值 " + value + " 小于标签 " + tag.name() + " 的最小值 " + tag.min()));
        }
        if (tag.max() != null && value.compareTo(BigDecimal.valueOf(tag.max())) > 0) {
            errors.add(new ValidationError(ValidationErrorCode.NUMBER_OUT_OF_RANGE, path,
                    "取值 " + value + " 大于标签 " + tag.name() + " 的最大值 " + tag.max()));
        }
    }

    private void validateBooleanValue(JsonNode value, String path, List<ValidationError> errors) {
        if (value == null || !value.isBoolean()) {
            errors.add(new ValidationError(ValidationErrorCode.INVALID_VALUE, path,
                    "布尔标签取值应为 true / false"));
        }
    }

    private void validateStringSetValue(TagDefinition tag, JsonNode value, String path,
                                        List<ValidationError> errors) {
        if (value == null || !value.isTextual()) {
            errors.add(new ValidationError(ValidationErrorCode.INVALID_VALUE, path,
                    "集合标签取值应为单个字符串"));
            return;
        }
        if (!tag.allowedValues().contains(value.asText())) {
            errors.add(new ValidationError(ValidationErrorCode.VALUE_NOT_ALLOWED, path,
                    "取值 [" + value.asText() + "] 不在允许集合内: " + tag.allowedValues()));
        }
    }
}
