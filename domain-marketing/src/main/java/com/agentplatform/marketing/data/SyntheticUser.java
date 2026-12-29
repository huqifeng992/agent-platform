package com.agentplatform.marketing.data;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 合成用户画像：仅用于本地/开源演示，字段与 TagCatalog 中的标签一一对应。 */
public record SyntheticUser(
        int id,
        String gender,
        String city,
        int age,
        String memberLevel,
        int registerDays,
        List<String> browseCategories30d,
        int lastActiveDays,
        int paidOrderCount7d,
        double paidAmount90d,
        int claimedCoupon7d,
        int loyaltyPoints,
        boolean appInstalled,
        boolean marketingOptOut,
        boolean riskBlacklist
) {
    public SyntheticUser {
        browseCategories30d = browseCategories30d == null ? List.of() : List.copyOf(browseCategories30d);
    }

    /** 以标签名为 key 的属性视图，供圈选引擎统一求值。 */
    public Map<String, Object> attributes() {
        Map<String, Object> attrs = new LinkedHashMap<>();
        attrs.put("user.gender", gender);
        attrs.put("user.city", city);
        attrs.put("user.age", age);
        attrs.put("user.member_level", memberLevel);
        attrs.put("user.register_days", registerDays);
        attrs.put("behavior.browse_category_30d", browseCategories30d);
        attrs.put("behavior.last_active_days", lastActiveDays);
        attrs.put("order.paid_order_count_7d", paidOrderCount7d);
        attrs.put("order.paid_amount_90d", paidAmount90d);
        attrs.put("coupon.claimed_7d", claimedCoupon7d);
        attrs.put("loyalty.points", loyaltyPoints);
        attrs.put("app.installed", appInstalled);
        attrs.put("consent.marketing_opt_out", marketingOptOut);
        attrs.put("risk.blacklist", riskBlacklist);
        return attrs;
    }
}
