package com.agentplatform.marketing.engine;

import com.agentplatform.marketing.data.SyntheticUser;
import com.agentplatform.marketing.dsl.Condition;
import com.agentplatform.marketing.dsl.LogicOp;
import com.agentplatform.marketing.dsl.Operator;
import com.agentplatform.marketing.dsl.SegmentDsl;
import com.agentplatform.marketing.guard.SegmentValidationException;
import com.agentplatform.marketing.guard.ValidationError;
import com.agentplatform.marketing.guard.ValidationErrorCode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SegmentEngineTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final SegmentEngine engine = new SegmentEngine();

    private static Condition cond(String tag, Operator op, Object value) {
        return new Condition(tag, op, MAPPER.valueToTree(value));
    }

    private static SegmentDsl and(Condition... conditions) {
        return new SegmentDsl("1.0", LogicOp.AND, List.of(conditions), null, null);
    }

    private static SegmentDsl andExcluding(List<Condition> conditions, List<Condition> excludes) {
        return new SegmentDsl("1.0", LogicOp.AND, conditions, excludes, null);
    }

    private static SyntheticUser user(int id, String gender, String city, int age,
                                      List<String> browse, int orders7d, int claimed7d, boolean optOut) {
        return new SyntheticUser(id, gender, city, age, "NORMAL", 100, browse, 3,
                orders7d, 0.0, claimed7d, 0, true, optOut, false);
    }

    private static SyntheticUser fullUser(int id, boolean appInstalled, boolean optOut) {
        return new SyntheticUser(id, "F", "上海", 30, "NORMAL", 100, List.of(), 3,
                0, 0.0, 0, 0, appInstalled, optOut, false);
    }

    private static List<Integer> ids(List<SyntheticUser> users) {
        return users.stream().map(SyntheticUser::id).toList();
    }

    @Test
    void andLogicAndExcludes() {
        SegmentDsl dsl = andExcluding(
                List.of(
                        cond("user.gender", Operator.EQ, "F"),
                        cond("user.city", Operator.IN, List.of("上海")),
                        cond("behavior.browse_category_30d", Operator.CONTAINS, "母婴"),
                        cond("order.paid_order_count_7d", Operator.EQ, 0)),
                List.of(cond("coupon.claimed_7d", Operator.GT, 0)));

        List<SyntheticUser> users = List.of(
                user(1, "F", "上海", 28, List.of("母婴", "美妆"), 0, 0, false),
                user(2, "F", "上海", 28, List.of("母婴"), 1, 0, false),
                user(3, "M", "上海", 28, List.of("母婴"), 0, 0, false),
                user(4, "F", "北京", 28, List.of("母婴"), 0, 0, false),
                user(5, "F", "上海", 28, List.of("美妆"), 0, 0, false),
                user(6, "F", "上海", 28, List.of("母婴"), 0, 1, false));

        SegmentEstimate estimate = engine.estimate(dsl, users, 10);

        assertThat(estimate.totalUsers()).isEqualTo(6);
        assertThat(estimate.matchedCount()).isEqualTo(1);
        assertThat(estimate.reachCount()).isEqualTo(1);
        assertThat(estimate.capped()).isFalse();
        assertThat(ids(estimate.sample())).containsExactly(1);
        assertThat(estimate.matchedRate()).isEqualTo(1.0 / 6);
    }

    @Test
    void orLogic() {
        SegmentDsl dsl = new SegmentDsl("1.0", LogicOp.OR, List.of(
                cond("user.city", Operator.EQ, "上海"),
                cond("user.age", Operator.GTE, 30)), null, null);
        List<SyntheticUser> users = List.of(
                user(1, "F", "上海", 20, List.of(), 0, 0, false),
                user(2, "F", "北京", 35, List.of(), 0, 0, false),
                user(3, "F", "北京", 20, List.of(), 0, 0, false),
                user(4, "F", "上海", 30, List.of(), 0, 0, false));

        SegmentEstimate estimate = engine.estimate(dsl, users, 10);

        assertThat(ids(estimate.sample())).containsExactly(1, 2, 4);
        assertThat(estimate.matchedCount()).isEqualTo(3);
    }

    @Test
    void excludesUseOrSemantics() {
        SegmentDsl dsl = andExcluding(
                List.of(cond("user.gender", Operator.EQ, "F")),
                List.of(
                        cond("consent.marketing_opt_out", Operator.EQ, true),
                        cond("coupon.claimed_7d", Operator.GT, 2)));
        List<SyntheticUser> users = List.of(
                user(1, "F", "上海", 28, List.of(), 0, 0, true),
                user(2, "F", "上海", 28, List.of(), 0, 3, false),
                user(3, "F", "上海", 28, List.of(), 0, 2, false),
                user(4, "M", "上海", 28, List.of(), 0, 0, false));

        SegmentEstimate estimate = engine.estimate(dsl, users, 10);

        assertThat(ids(estimate.sample())).containsExactly(3);
        assertThat(estimate.matchedCount()).isEqualTo(1);
    }

    @Test
    void numericOperatorsAndBoundaries() {
        List<SyntheticUser> users = List.of(
                user(1, "F", "上海", 19, List.of(), 0, 0, false),
                user(2, "F", "上海", 20, List.of(), 0, 0, false),
                user(3, "F", "上海", 30, List.of(), 0, 0, false),
                user(4, "F", "上海", 31, List.of(), 0, 0, false),
                user(5, "F", "上海", 40, List.of(), 0, 0, false));

        assertThat(engine.estimate(and(cond("user.age", Operator.GT, 30)), users, 10).matchedCount()).isEqualTo(2);
        assertThat(engine.estimate(and(cond("user.age", Operator.GTE, 30)), users, 10).matchedCount()).isEqualTo(3);
        assertThat(engine.estimate(and(cond("user.age", Operator.LT, 30)), users, 10).matchedCount()).isEqualTo(2);
        assertThat(engine.estimate(and(cond("user.age", Operator.LTE, 30)), users, 10).matchedCount()).isEqualTo(3);
        assertThat(engine.estimate(and(cond("user.age", Operator.BETWEEN, List.of(20, 30))), users, 10).matchedCount()).isEqualTo(2);
        assertThat(engine.estimate(and(cond("user.age", Operator.EQ, 30)), users, 10).matchedCount()).isEqualTo(1);
        assertThat(engine.estimate(and(cond("user.age", Operator.NEQ, 30)), users, 10).matchedCount()).isEqualTo(4);
    }

    @Test
    void stringSetContainsAndNotContains() {
        List<SyntheticUser> users = List.of(
                user(1, "F", "上海", 28, List.of("母婴", "美妆"), 0, 0, false),
                user(2, "F", "上海", 28, List.of("美妆"), 0, 0, false),
                user(3, "F", "上海", 28, List.of(), 0, 0, false));

        SegmentEstimate contains = engine.estimate(
                and(cond("behavior.browse_category_30d", Operator.CONTAINS, "母婴")), users, 10);
        SegmentEstimate notContains = engine.estimate(
                and(cond("behavior.browse_category_30d", Operator.NOT_CONTAINS, "母婴")), users, 10);

        assertThat(ids(contains.sample())).containsExactly(1);
        assertThat(ids(notContains.sample())).containsExactly(2, 3);
    }

    @Test
    void enumInAndNotIn() {
        List<SyntheticUser> users = List.of(
                user(1, "F", "上海", 28, List.of(), 0, 0, false),
                user(2, "F", "北京", 28, List.of(), 0, 0, false),
                user(3, "F", "广州", 28, List.of(), 0, 0, false),
                user(4, "F", "深圳", 28, List.of(), 0, 0, false));

        SegmentEstimate in = engine.estimate(
                and(cond("user.city", Operator.IN, List.of("上海", "北京"))), users, 10);
        SegmentEstimate notIn = engine.estimate(
                and(cond("user.city", Operator.NOT_IN, List.of("上海", "北京"))), users, 10);

        assertThat(ids(in.sample())).containsExactly(1, 2);
        assertThat(ids(notIn.sample())).containsExactly(3, 4);
    }

    @Test
    void booleanOperators() {
        List<SyntheticUser> users = List.of(
                fullUser(1, true, false),
                fullUser(2, false, true),
                fullUser(3, false, false));

        assertThat(engine.estimate(and(cond("app.installed", Operator.EQ, true)), users, 10).matchedCount()).isEqualTo(1);
        assertThat(engine.estimate(and(cond("app.installed", Operator.NEQ, true)), users, 10).matchedCount()).isEqualTo(2);
        assertThat(engine.estimate(and(cond("consent.marketing_opt_out", Operator.EQ, true)), users, 10).matchedCount()).isEqualTo(1);
        assertThat(engine.estimate(and(cond("consent.marketing_opt_out", Operator.EQ, false)), users, 10).matchedCount()).isEqualTo(2);
    }

    @Test
    void maxReachCapsReachCountButKeepsMatchedCount() {
        List<SyntheticUser> users = List.of(
                user(1, "F", "上海", 28, List.of(), 0, 0, false),
                user(2, "F", "上海", 28, List.of(), 0, 0, false),
                user(3, "F", "上海", 28, List.of(), 0, 0, false),
                user(4, "F", "上海", 28, List.of(), 0, 0, false),
                user(5, "F", "上海", 28, List.of(), 0, 0, false));

        SegmentDsl capped = new SegmentDsl("1.0", LogicOp.AND,
                List.of(cond("user.gender", Operator.EQ, "F")), null, 2);
        SegmentDsl exact = new SegmentDsl("1.0", LogicOp.AND,
                List.of(cond("user.gender", Operator.EQ, "F")), null, 5);
        SegmentDsl looser = new SegmentDsl("1.0", LogicOp.AND,
                List.of(cond("user.gender", Operator.EQ, "F")), null, 10);

        SegmentEstimate cappedEstimate = engine.estimate(capped, users, 10);
        assertThat(cappedEstimate.matchedCount()).isEqualTo(5);
        assertThat(cappedEstimate.reachCount()).isEqualTo(2);
        assertThat(cappedEstimate.capped()).isTrue();
        assertThat(cappedEstimate.sample()).hasSize(5);

        assertThat(engine.estimate(exact, users, 10).capped()).isFalse();
        assertThat(engine.estimate(exact, users, 10).reachCount()).isEqualTo(5);
        assertThat(engine.estimate(looser, users, 10).capped()).isFalse();
        assertThat(engine.estimate(looser, users, 10).reachCount()).isEqualTo(5);
    }

    @Test
    void respectsSampleSize() {
        List<SyntheticUser> users = List.of(
                user(1, "F", "上海", 28, List.of(), 0, 0, false),
                user(2, "F", "上海", 28, List.of(), 0, 0, false),
                user(3, "F", "上海", 28, List.of(), 0, 0, false),
                user(4, "F", "上海", 28, List.of(), 0, 0, false),
                user(5, "F", "上海", 28, List.of(), 0, 0, false),
                user(6, "F", "上海", 28, List.of(), 0, 0, false));
        SegmentDsl dsl = and(cond("user.gender", Operator.EQ, "F"));

        assertThat(engine.estimate(dsl, users, 2).sample()).hasSize(2);
        assertThat(engine.estimate(dsl, users, 0).sample()).isEmpty();
        assertThat(engine.estimate(dsl, users).sample()).hasSize(5);
        assertThat(engine.estimate(dsl, users, 100).sample()).hasSize(6);
    }

    @Test
    void handlesEmptyUserList() {
        SegmentEstimate estimate = engine.estimate(and(cond("user.gender", Operator.EQ, "F")), List.of(), 5);

        assertThat(estimate.totalUsers()).isZero();
        assertThat(estimate.matchedCount()).isZero();
        assertThat(estimate.reachCount()).isZero();
        assertThat(estimate.capped()).isFalse();
        assertThat(estimate.matchedRate()).isZero();
        assertThat(estimate.sample()).isEmpty();
    }

    @Test
    void rejectsInvalidDslBeforeExecution() {
        SegmentDsl invalid = and(cond("user.income_level", Operator.GTE, 10_000));

        assertThatThrownBy(() -> engine.estimate(invalid, List.of(), 5))
                .isInstanceOf(SegmentValidationException.class)
                .satisfies(e -> assertThat(((SegmentValidationException) e).errors())
                        .extracting(ValidationError::code)
                        .containsExactly(ValidationErrorCode.UNKNOWN_TAG));
    }
}
