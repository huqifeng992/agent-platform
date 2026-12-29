package com.agentplatform.marketing.tag;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** 合成标签库：P0 阶段内置的一套营销标签元数据。 */
public final class TagCatalog {

    private static final List<TagDefinition> TAGS = List.of(
            TagDefinition.enumTag("user.gender", "用户性别（F=女，M=男，UNKNOWN=未知）", List.of("F", "M", "UNKNOWN")),
            TagDefinition.enumTag("user.city", "用户常驻城市",
                    List.of("上海", "北京", "广州", "深圳", "杭州", "成都", "武汉", "南京", "西安", "重庆")),
            TagDefinition.numberTag("user.age", "用户年龄（周岁）", 18, 65),
            TagDefinition.enumTag("user.member_level", "会员等级", List.of("NORMAL", "SILVER", "GOLD", "PLATINUM")),
            TagDefinition.numberTag("user.register_days", "注册距今天数", 0, 3650),
            TagDefinition.stringSetTag("behavior.browse_category_30d", "近30天浏览过的商品品类集合",
                    List.of("母婴", "美妆", "数码", "服饰", "食品", "家居")),
            TagDefinition.numberTag("behavior.last_active_days", "最近一次活跃距今天数", 0, 365),
            TagDefinition.numberTag("order.paid_order_count_7d", "近7天已支付订单数", 0, 100),
            TagDefinition.numberTag("order.paid_amount_90d", "近90天已支付订单金额（元）", 0, 1_000_000),
            TagDefinition.numberTag("coupon.claimed_7d", "近7天已领取优惠券张数", 0, 100),
            TagDefinition.numberTag("loyalty.points", "当前可用积分", 0, 1_000_000),
            TagDefinition.booleanTag("app.installed", "是否安装 App", true),
            TagDefinition.booleanTag("consent.marketing_opt_out", "是否已退订营销触达（true=已退订，应排除）", true),
            TagDefinition.booleanTag("risk.blacklist", "风控黑名单标识（敏感标签，禁止用于营销圈选）", false)
    );

    private static final Map<String, TagDefinition> BY_NAME;

    static {
        Map<String, TagDefinition> map = new LinkedHashMap<>();
        for (TagDefinition tag : TAGS) {
            map.put(tag.name(), tag);
        }
        BY_NAME = Map.copyOf(map);
    }

    private TagCatalog() {
    }

    public static List<TagDefinition> all() {
        return TAGS;
    }

    public static Optional<TagDefinition> find(String name) {
        return name == null ? Optional.empty() : Optional.ofNullable(BY_NAME.get(name));
    }
}
