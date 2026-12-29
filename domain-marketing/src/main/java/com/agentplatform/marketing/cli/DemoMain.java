package com.agentplatform.marketing.cli;

import com.agentplatform.marketing.data.SyntheticDataGenerator;
import com.agentplatform.marketing.data.SyntheticUser;
import com.agentplatform.marketing.dsl.DslParseException;
import com.agentplatform.marketing.dsl.SegmentDsl;
import com.agentplatform.marketing.dsl.SegmentDslParser;
import com.agentplatform.marketing.engine.SegmentEngine;
import com.agentplatform.marketing.engine.SegmentEstimate;
import com.agentplatform.marketing.guard.SegmentValidationException;
import com.agentplatform.marketing.guard.SegmentValidator;
import com.agentplatform.marketing.guard.ValidationError;
import com.agentplatform.marketing.guard.ValidationResult;
import com.agentplatform.marketing.tag.TagCatalog;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * P0 确定性内核演示：不依赖任何 LLM，走通 合成数据 → DSL 解析 → 校验 → 圈选试算。
 * 运行：mvn -q -pl domain-marketing compile exec:java
 */
public final class DemoMain {

    private static final int DEFAULT_USER_COUNT = 50_000;
    private static final long SEED = 42L;

    private DemoMain() {
    }

    public static void main(String[] args) {
        int userCount = args.length > 0 ? Integer.parseInt(args[0]) : DEFAULT_USER_COUNT;
        System.out.println("=== Agent Platform P0 Demo（确定性内核，无 LLM）===");
        System.out.println("标签库: " + TagCatalog.all().size() + " 个标签");
        System.out.println("生成合成用户: " + userCount + "（seed=" + SEED + "）...");
        var users = new SyntheticDataGenerator().generate(userCount, SEED);

        SegmentValidator validator = new SegmentValidator();
        SegmentEngine engine = new SegmentEngine(validator);

        System.out.println();
        System.out.println("--- Demo 1: 合法圈选意图 ---");
        System.out.println("自然语言: 近30天浏览过母婴、近7天未下单且未领券的上海女性（上限10万）");
        runValid(validator, engine, users, "/demo/segment_valid.json", true);

        System.out.println();
        System.out.println("--- Demo 2: 非法 DSL（校验器拦截）---");
        runInvalid(validator, engine);

        System.out.println();
        System.out.println("--- Demo 3: 合法但触达人数超过 maxReach（预算护栏截断）---");
        System.out.println("自然语言: 非退订的银卡及以上女性会员，触达上限500");
        runValid(validator, engine, users, "/demo/segment_reach_capped.json", false);
    }

    private static void runValid(SegmentValidator validator, SegmentEngine engine,
                                 java.util.List<SyntheticUser> users, String resource, boolean printSample) {
        SegmentDsl dsl = SegmentDslParser.parse(readResource(resource));
        ValidationResult validation = validator.validate(dsl);
        if (!validation.valid()) {
            printErrors(validation);
            return;
        }
        System.out.println("校验: PASS");
        SegmentEstimate estimate = engine.estimate(dsl, users, 5);
        System.out.printf(Locale.ROOT, "试算: 总用户=%d, 命中=%d (%.2f%%), 可触达=%d, 是否截断=%s%n",
                estimate.totalUsers(), estimate.matchedCount(), estimate.matchedRate() * 100,
                estimate.reachCount(), estimate.capped() ? "是（maxReach=" + dsl.maxReach() + "）" : "否");
        if (printSample) {
            System.out.println("命中样本:");
            for (SyntheticUser user : estimate.sample()) {
                System.out.println("  " + describe(user));
            }
        }
    }

    private static void runInvalid(SegmentValidator validator, SegmentEngine engine) {
        SegmentDsl dsl;
        try {
            dsl = SegmentDslParser.parse(readResource("/demo/segment_invalid.json"));
        } catch (DslParseException e) {
            System.out.println("解析失败: " + e.getMessage());
            return;
        }
        ValidationResult validation = validator.validate(dsl);
        printErrors(validation);
        try {
            engine.estimate(dsl, java.util.List.of());
            System.out.println("错误: 非法 DSL 不应被执行");
        } catch (SegmentValidationException e) {
            System.out.println("执行层兜底: 已阻断非法 DSL 执行（" + e.errors().size() + " 个错误）");
        }
    }

    private static void printErrors(ValidationResult validation) {
        System.out.println("校验: FAIL（" + validation.errors().size() + " 个错误）");
        for (ValidationError error : validation.errors()) {
            System.out.println("  - " + error.code() + " @ " + error.path() + ": " + error.message());
        }
    }

    private static String describe(SyntheticUser user) {
        String gender = switch (user.gender()) {
            case "F" -> "女";
            case "M" -> "男";
            default -> "未知";
        };
        return String.format(Locale.ROOT,
                "#%d %s/%s/%d岁 会员=%s 近30天浏览=%s 近7天订单=%d 近7天领券=%d 已退订营销=%s",
                user.id(), gender, user.city(), user.age(), user.memberLevel(),
                user.browseCategories30d(), user.paidOrderCount7d(), user.claimedCoupon7d(),
                user.marketingOptOut());
    }

    private static String readResource(String path) {
        try (InputStream in = DemoMain.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException("classpath 资源不存在: " + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
