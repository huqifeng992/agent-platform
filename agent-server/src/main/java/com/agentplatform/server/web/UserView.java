package com.agentplatform.server.web;

import com.agentplatform.marketing.data.SyntheticUser;

import java.util.List;

/** 试算样本用户的 API 视图。 */
public record UserView(
        int id,
        String gender,
        String city,
        int age,
        String memberLevel,
        List<String> browseCategories30d,
        int paidOrderCount7d,
        int claimedCoupon7d,
        boolean marketingOptOut
) {
    public static UserView from(SyntheticUser user) {
        return new UserView(user.id(), user.gender(), user.city(), user.age(), user.memberLevel(),
                user.browseCategories30d(), user.paidOrderCount7d(), user.claimedCoupon7d(), user.marketingOptOut());
    }
}
