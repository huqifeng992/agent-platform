package com.agentplatform.marketing.dsl;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SegmentDslParserTest {

    private static final String VALID = """
            {
              "version": "1.0",
              "logic": "AND",
              "conditions": [
                {"tag": "user.gender", "op": "EQ", "value": "F"},
                {"tag": "user.city", "op": "IN", "value": ["上海", "北京"]}
              ],
              "excludes": [
                {"tag": "coupon.claimed_7d", "op": "GT", "value": 0}
              ],
              "maxReach": 1000
            }
            """;

    @Test
    void parsesValidDsl() {
        SegmentDsl dsl = SegmentDslParser.parse(VALID);

        assertThat(dsl.version()).isEqualTo("1.0");
        assertThat(dsl.logic()).isEqualTo(LogicOp.AND);
        assertThat(dsl.conditions()).hasSize(2);
        assertThat(dsl.conditions().get(0).tag()).isEqualTo("user.gender");
        assertThat(dsl.conditions().get(0).op()).isEqualTo(Operator.EQ);
        assertThat(dsl.conditions().get(0).value().asText()).isEqualTo("F");
        assertThat(dsl.excludes()).hasSize(1);
        assertThat(dsl.excludes().get(0).op()).isEqualTo(Operator.GT);
        assertThat(dsl.maxReach()).isEqualTo(1000);
    }

    @Test
    void roundTripsThroughJson() {
        SegmentDsl dsl = SegmentDslParser.parse(VALID);

        SegmentDsl reparsed = SegmentDslParser.parse(SegmentDslParser.toJson(dsl));

        assertThat(reparsed).isEqualTo(dsl);
    }

    @Test
    void rejectsUnknownField() {
        String json = """
                {"version": "1.0", "logic": "AND",
                 "conditions": [{"tag": "user.gender", "op": "EQ", "value": "F"}],
                 "unexpected": true}
                """;

        assertThatThrownBy(() -> SegmentDslParser.parse(json))
                .isInstanceOf(DslParseException.class)
                .hasMessageContaining("unexpected");
    }

    @Test
    void rejectsInvalidOperator() {
        String json = """
                {"version": "1.0", "logic": "AND",
                 "conditions": [{"tag": "user.gender", "op": "LIKE", "value": "F"}]}
                """;

        assertThatThrownBy(() -> SegmentDslParser.parse(json))
                .isInstanceOf(DslParseException.class);
    }

    @Test
    void rejectsMalformedJson() {
        assertThatThrownBy(() -> SegmentDslParser.parse("{not-json"))
                .isInstanceOf(DslParseException.class);
    }

    @Test
    void rejectsBlankInput() {
        assertThatThrownBy(() -> SegmentDslParser.parse("  "))
                .isInstanceOf(DslParseException.class);
    }
}
