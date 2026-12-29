package com.agentplatform.marketing.guard;

import com.agentplatform.marketing.dsl.Condition;
import com.agentplatform.marketing.dsl.LogicOp;
import com.agentplatform.marketing.dsl.Operator;
import com.agentplatform.marketing.dsl.SegmentDsl;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

class SegmentValidatorTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final SegmentValidator validator = new SegmentValidator();

    private static Condition cond(String tag, Operator op, Object value) {
        return new Condition(tag, op, MAPPER.valueToTree(value));
    }

    private static SegmentDsl dsl(LogicOp logic, List<Condition> conditions, List<Condition> excludes, Integer maxReach) {
        return new SegmentDsl("1.0", logic, conditions, excludes, maxReach);
    }

    private static SegmentDsl and(Condition... conditions) {
        return dsl(LogicOp.AND, List.of(conditions), null, null);
    }

    private static List<ValidationErrorCode> codes(SegmentDsl dsl, SegmentValidator validator) {
        ValidationResult result = validator.validate(dsl);
        return result.errors().stream().map(ValidationError::code).toList();
    }

    private List<ValidationErrorCode> codes(SegmentDsl dsl) {
        return codes(dsl, validator);
    }

    @Test
    void validDslPasses() {
        SegmentDsl dsl = dsl(LogicOp.AND, List.of(
                cond("user.gender", Operator.EQ, "F"),
                cond("user.city", Operator.IN, List.of("上海", "北京")),
                cond("user.age", Operator.BETWEEN, List.of(20, 35)),
                cond("behavior.browse_category_30d", Operator.CONTAINS, "母婴"),
                cond("app.installed", Operator.EQ, true)
        ), List.of(cond("consent.marketing_opt_out", Operator.EQ, true)), 100_000);

        ValidationResult result = validator.validate(dsl);

        assertThat(result.valid()).isTrue();
        assertThat(result.errors()).isEmpty();
    }

    @Test
    void rejectsNullDsl() {
        assertThat(codes(null)).containsExactly(ValidationErrorCode.INVALID_DSL);
    }

    @Test
    void rejectsUnsupportedVersion() {
        SegmentDsl dsl = new SegmentDsl("2.0", LogicOp.AND,
                List.of(cond("user.gender", Operator.EQ, "F")), null, null);

        assertThat(codes(dsl)).containsExactly(ValidationErrorCode.INVALID_VERSION);
    }

    @Test
    void rejectsMissingLogic() {
        SegmentDsl dsl = dsl(null, List.of(cond("user.gender", Operator.EQ, "F")), null, null);

        assertThat(codes(dsl)).containsExactly(ValidationErrorCode.INVALID_LOGIC);
    }

    @Test
    void rejectsEmptyConditions() {
        assertThat(codes(dsl(LogicOp.AND, List.of(), null, null)))
                .containsExactly(ValidationErrorCode.EMPTY_CONDITIONS);
        assertThat(codes(dsl(LogicOp.AND, null, null, null)))
                .containsExactly(ValidationErrorCode.EMPTY_CONDITIONS);
    }

    @Test
    void rejectsTooManyConditions() {
        SegmentValidator strict = new SegmentValidator(new GuardPolicy(1_000_000, 2));
        SegmentDsl dsl = and(
                cond("user.gender", Operator.EQ, "F"),
                cond("user.city", Operator.EQ, "上海"),
                cond("user.age", Operator.GTE, 18));

        assertThat(codes(dsl, strict)).containsExactly(ValidationErrorCode.TOO_MANY_CONDITIONS);
        assertThat(codes(dsl, validator)).isEmpty();
    }

    @Test
    void rejectsUnknownTag() {
        assertThat(codes(and(cond("user.income_level", Operator.GTE, 10_000))))
                .containsExactly(ValidationErrorCode.UNKNOWN_TAG);
    }

    @Test
    void rejectsNonQueryableTag() {
        assertThat(codes(and(cond("risk.blacklist", Operator.EQ, false))))
                .containsExactly(ValidationErrorCode.TAG_NOT_QUERYABLE);
    }

    @Test
    void rejectsBlankTagName() {
        assertThat(codes(and(cond(" ", Operator.EQ, "F"), cond(null, Operator.EQ, "F"))))
                .containsExactly(ValidationErrorCode.UNKNOWN_TAG, ValidationErrorCode.UNKNOWN_TAG);
    }

    @Test
    void rejectsDuplicateTagWithinConditions() {
        assertThat(codes(and(
                cond("user.city", Operator.EQ, "上海"),
                cond("user.city", Operator.EQ, "北京"))))
                .containsExactly(ValidationErrorCode.DUPLICATE_TAG);
    }

    @Test
    void rejectsDuplicateTagAcrossConditionsAndExcludes() {
        SegmentDsl dsl = dsl(LogicOp.AND,
                List.of(cond("user.city", Operator.EQ, "上海")),
                List.of(cond("user.city", Operator.EQ, "上海")),
                null);

        assertThat(codes(dsl)).containsExactly(ValidationErrorCode.DUPLICATE_TAG);
    }

    @Test
    void rejectsNullConditionEntry() {
        List<Condition> conditions = new ArrayList<>();
        conditions.add(null);

        assertThat(codes(dsl(LogicOp.AND, conditions, null, null)))
                .containsExactly(ValidationErrorCode.INVALID_CONDITION);
    }

    @Test
    void rejectsNullOperator() {
        SegmentDsl dsl = and(new Condition("user.gender", null, MAPPER.valueToTree("F")));

        assertThat(codes(dsl)).containsExactly(ValidationErrorCode.INVALID_OPERATOR);
    }

    @Test
    void rejectsOperatorNotAllowedForEnum() {
        assertThat(codes(and(cond("user.gender", Operator.GT, 1))))
                .containsExactly(ValidationErrorCode.INVALID_OPERATOR);
    }

    @Test
    void rejectsOperatorNotAllowedForNumber() {
        assertThat(codes(and(cond("user.age", Operator.CONTAINS, "30"))))
                .containsExactly(ValidationErrorCode.INVALID_OPERATOR);
    }

    @Test
    void rejectsOperatorNotAllowedForStringSet() {
        assertThat(codes(and(cond("behavior.browse_category_30d", Operator.EQ, "母婴"))))
                .containsExactly(ValidationErrorCode.INVALID_OPERATOR);
    }

    @Test
    void rejectsEnumValueNotAllowed() {
        ValidationResult result = validator.validate(and(cond("user.gender", Operator.EQ, "X")));

        assertThat(result.errors()).extracting(ValidationError::code, ValidationError::path)
                .containsExactly(tuple(ValidationErrorCode.VALUE_NOT_ALLOWED, "conditions[0].value"));
    }

    @Test
    void rejectsEnumValueWithWrongType() {
        assertThat(codes(and(cond("user.gender", Operator.EQ, 1))))
                .containsExactly(ValidationErrorCode.INVALID_VALUE);
    }

    @Test
    void rejectsEmptyInList() {
        assertThat(codes(and(cond("user.city", Operator.IN, List.of()))))
                .containsExactly(ValidationErrorCode.INVALID_VALUE);
    }

    @Test
    void rejectsInListWithNonStringOrDisallowedValues() {
        List<Object> withNonString = Arrays.asList("上海", 1);
        assertThat(codes(and(cond("user.city", Operator.IN, withNonString))))
                .containsExactly(ValidationErrorCode.INVALID_VALUE);

        ValidationResult result = validator.validate(and(cond("user.city", Operator.IN, List.of("上海", "东京"))));
        assertThat(result.errors()).extracting(ValidationError::code, ValidationError::path)
                .containsExactly(tuple(ValidationErrorCode.VALUE_NOT_ALLOWED, "conditions[0].value[1]"));
    }

    @Test
    void rejectsNullValue() {
        SegmentDsl dsl = and(new Condition("user.gender", Operator.EQ, null));

        assertThat(codes(dsl)).containsExactly(ValidationErrorCode.INVALID_VALUE);
    }

    @Test
    void rejectsNumberOutOfRange() {
        assertThat(codes(and(cond("user.age", Operator.GT, 100))))
                .containsExactly(ValidationErrorCode.NUMBER_OUT_OF_RANGE);
        assertThat(codes(and(cond("user.age", Operator.LT, 10))))
                .containsExactly(ValidationErrorCode.NUMBER_OUT_OF_RANGE);
    }

    @Test
    void rejectsNumberWithNonNumericValue() {
        assertThat(codes(and(cond("user.age", Operator.EQ, "30"))))
                .containsExactly(ValidationErrorCode.INVALID_VALUE);
    }

    @Test
    void validatesBetweenValue() {
        assertThat(codes(and(cond("user.age", Operator.BETWEEN, List.of(20)))))
                .containsExactly(ValidationErrorCode.INVALID_VALUE);
        assertThat(codes(and(cond("user.age", Operator.BETWEEN, List.of(40, 20)))))
                .containsExactly(ValidationErrorCode.INVALID_VALUE);
        assertThat(codes(and(cond("user.age", Operator.BETWEEN, List.of(10, 70)))))
                .containsExactly(ValidationErrorCode.NUMBER_OUT_OF_RANGE, ValidationErrorCode.NUMBER_OUT_OF_RANGE);
        assertThat(codes(and(cond("user.age", Operator.BETWEEN, List.of(18, 65))))).isEmpty();
    }

    @Test
    void rejectsBooleanWithNonBooleanValue() {
        assertThat(codes(and(cond("app.installed", Operator.EQ, "yes"))))
                .containsExactly(ValidationErrorCode.INVALID_VALUE);
    }

    @Test
    void rejectsStringSetValueNotAllowedOrWrongType() {
        assertThat(codes(and(cond("behavior.browse_category_30d", Operator.CONTAINS, "汽车"))))
                .containsExactly(ValidationErrorCode.VALUE_NOT_ALLOWED);
        assertThat(codes(and(cond("behavior.browse_category_30d", Operator.CONTAINS, List.of("母婴")))))
                .containsExactly(ValidationErrorCode.INVALID_VALUE);
    }

    @Test
    void rejectsInvalidMaxReach() {
        SegmentDsl zero = dsl(LogicOp.AND, List.of(cond("user.gender", Operator.EQ, "F")), null, 0);
        SegmentDsl negative = dsl(LogicOp.AND, List.of(cond("user.gender", Operator.EQ, "F")), null, -5);

        assertThat(codes(zero)).containsExactly(ValidationErrorCode.INVALID_MAX_REACH);
        assertThat(codes(negative)).containsExactly(ValidationErrorCode.INVALID_MAX_REACH);
    }

    @Test
    void rejectsMaxReachExceedingPolicyCap() {
        SegmentDsl dsl = dsl(LogicOp.AND, List.of(cond("user.gender", Operator.EQ, "F")), null, 1_000_001);

        assertThat(codes(dsl)).containsExactly(ValidationErrorCode.MAX_REACH_EXCEEDED);
    }

    @Test
    void validatesExcludesBlockToo() {
        SegmentDsl dsl = dsl(LogicOp.AND,
                List.of(cond("user.gender", Operator.EQ, "F")),
                List.of(cond("unknown.tag", Operator.EQ, "x")),
                null);

        ValidationResult result = validator.validate(dsl);

        assertThat(result.errors()).extracting(ValidationError::code, ValidationError::path)
                .containsExactly(tuple(ValidationErrorCode.UNKNOWN_TAG, "excludes[0].tag"));
    }

    @Test
    void collectsAllErrorsAtOnce() {
        SegmentDsl dsl = dsl(LogicOp.AND, List.of(
                cond("user.gender", Operator.GT, 1),
                cond("user.city", Operator.EQ, "东京"),
                cond("user.income_level", Operator.GTE, 10_000),
                cond("risk.blacklist", Operator.EQ, false)
        ), null, 0);

        assertThat(codes(dsl)).containsExactly(
                ValidationErrorCode.INVALID_MAX_REACH,
                ValidationErrorCode.INVALID_OPERATOR,
                ValidationErrorCode.VALUE_NOT_ALLOWED,
                ValidationErrorCode.UNKNOWN_TAG,
                ValidationErrorCode.TAG_NOT_QUERYABLE);
    }
}
