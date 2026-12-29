package com.agentplatform.marketing.data;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * 合成用户数据生成器：纯 Java、无外部依赖、按 seed 确定性生成。
 * 同一 seed 永远产出完全相同的用户集合，保证评测与回归可复现。
 */
public final class SyntheticDataGenerator {

    private static final String[] GENDERS = {"F", "M", "UNKNOWN"};
    private static final int[] GENDER_WEIGHTS = {54, 45, 1};

    private static final String[] CITIES = {"上海", "北京", "广州", "深圳", "杭州", "成都", "武汉", "南京", "西安", "重庆"};
    private static final int[] CITY_WEIGHTS = {12, 12, 11, 11, 10, 10, 9, 8, 8, 9};

    private static final String[] MEMBER_LEVELS = {"NORMAL", "SILVER", "GOLD", "PLATINUM"};
    private static final int[] MEMBER_LEVEL_WEIGHTS = {55, 25, 15, 5};

    private static final String[] CATEGORIES = {"母婴", "美妆", "数码", "服饰", "食品", "家居"};
    private static final double[] BROWSE_PROBABILITIES = {0.20, 0.25, 0.15, 0.30, 0.35, 0.18};

    private static final int[] ORDERS_7D_WEIGHTS = {70, 18, 8, 3, 1};
    private static final int[] CLAIMED_7D_WEIGHTS = {75, 18, 5, 2};

    /**
     * @param count 生成用户数
     * @param seed  随机种子
     */
    public List<SyntheticUser> generate(int count, long seed) {
        if (count < 0) {
            throw new IllegalArgumentException("count 不能为负数: " + count);
        }
        Random random = new Random(seed);
        List<SyntheticUser> users = new ArrayList<>(count);
        for (int id = 1; id <= count; id++) {
            users.add(nextUser(id, random));
        }
        return users;
    }

    private SyntheticUser nextUser(int id, Random r) {
        String gender = GENDERS[weightedIndex(r, GENDER_WEIGHTS)];
        String city = CITIES[weightedIndex(r, CITY_WEIGHTS)];
        int age = 18 + r.nextInt(48);
        String memberLevel = MEMBER_LEVELS[weightedIndex(r, MEMBER_LEVEL_WEIGHTS)];
        int registerDays = 1 + r.nextInt(2000);

        List<String> categories = new ArrayList<>();
        for (int i = 0; i < CATEGORIES.length; i++) {
            if (r.nextDouble() < BROWSE_PROBABILITIES[i]) {
                categories.add(CATEGORIES[i]);
            }
        }

        int lastActiveDays = (int) (Math.pow(r.nextDouble(), 2) * 90);
        int paidOrderCount7d = weightedIndex(r, ORDERS_7D_WEIGHTS);
        double paidAmount90d = Math.round(Math.pow(r.nextDouble(), 2) * 20_000 * 100.0) / 100.0;
        int claimedCoupon7d = weightedIndex(r, CLAIMED_7D_WEIGHTS);
        int loyaltyPoints = r.nextInt(50_001);
        boolean appInstalled = r.nextInt(100) >= 8;
        boolean marketingOptOut = r.nextInt(100) < 8;
        boolean riskBlacklist = r.nextInt(100) < 1;

        return new SyntheticUser(id, gender, city, age, memberLevel, registerDays, categories,
                lastActiveDays, paidOrderCount7d, paidAmount90d, claimedCoupon7d, loyaltyPoints,
                appInstalled, marketingOptOut, riskBlacklist);
    }

    private static int weightedIndex(Random r, int[] weights) {
        int total = 0;
        for (int w : weights) {
            total += w;
        }
        int pick = r.nextInt(total);
        int cumulative = 0;
        for (int i = 0; i < weights.length; i++) {
            cumulative += weights[i];
            if (pick < cumulative) {
                return i;
            }
        }
        return weights.length - 1;
    }
}
