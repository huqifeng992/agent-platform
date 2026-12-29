package com.agentplatform.marketing.cli;

import com.agentplatform.marketing.data.SyntheticDataGenerator;
import com.agentplatform.marketing.data.SyntheticUser;
import com.agentplatform.marketing.dsl.SegmentDsl;
import com.agentplatform.marketing.dsl.SegmentDslParser;
import com.agentplatform.marketing.engine.SegmentEngine;
import com.agentplatform.marketing.engine.SegmentEstimate;
import com.agentplatform.marketing.guard.SegmentValidator;
import com.agentplatform.marketing.guard.ValidationError;
import com.agentplatform.marketing.guard.ValidationErrorCode;
import com.agentplatform.marketing.guard.ValidationResult;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 端到端验证 P0 链路：资源 DSL → 解析 → 校验 → 在合成数据上试算。 */
class EndToEndDemoTest {

    private final SegmentValidator validator = new SegmentValidator();
    private final SegmentEngine engine = new SegmentEngine(validator);
    private final List<SyntheticUser> users = new SyntheticDataGenerator().generate(5_000, 42L);

    private static String resource(String path) {
        try (InputStream in = EndToEndDemoTest.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException("classpath 资源不存在: " + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Test
    void validDemoDslMatchesExpectedUsers() {
        SegmentDsl dsl = SegmentDslParser.parse(resource("/demo/segment_valid.json"));

        ValidationResult validation = validator.validate(dsl);
        assertThat(validation.valid()).isTrue();

        SegmentEstimate estimate = engine.estimate(dsl, users, 20);

        assertThat(estimate.matchedCount()).isPositive();
        assertThat(estimate.capped()).isFalse();
        assertThat(estimate.sample()).isNotEmpty();
        for (SyntheticUser user : estimate.sample()) {
            assertThat(user.gender()).isEqualTo("F");
            assertThat(user.city()).isEqualTo("上海");
            assertThat(user.browseCategories30d()).contains("母婴");
            assertThat(user.paidOrderCount7d()).isZero();
            assertThat(user.claimedCoupon7d()).isZero();
        }
    }

    @Test
    void invalidDemoDslReportsAllExpectedErrors() {
        SegmentDsl dsl = SegmentDslParser.parse(resource("/demo/segment_invalid.json"));

        ValidationResult validation = validator.validate(dsl);

        assertThat(validation.valid()).isFalse();
        assertThat(validation.errors()).extracting(ValidationError::code).containsExactly(
                ValidationErrorCode.INVALID_MAX_REACH,
                ValidationErrorCode.INVALID_OPERATOR,
                ValidationErrorCode.VALUE_NOT_ALLOWED,
                ValidationErrorCode.UNKNOWN_TAG,
                ValidationErrorCode.TAG_NOT_QUERYABLE);
    }

    @Test
    void reachCappedDemoDslIsTruncatedByGuardPolicy() {
        SegmentDsl dsl = SegmentDslParser.parse(resource("/demo/segment_reach_capped.json"));

        assertThat(validator.validate(dsl).valid()).isTrue();
        SegmentEstimate estimate = engine.estimate(dsl, users, 5);

        assertThat(estimate.matchedCount()).isGreaterThan(500);
        assertThat(estimate.reachCount()).isEqualTo(500);
        assertThat(estimate.capped()).isTrue();
        for (SyntheticUser user : estimate.sample()) {
            assertThat(user.gender()).isEqualTo("F");
            assertThat(user.memberLevel()).isIn("SILVER", "GOLD", "PLATINUM");
            assertThat(user.marketingOptOut()).isFalse();
        }
    }
}
