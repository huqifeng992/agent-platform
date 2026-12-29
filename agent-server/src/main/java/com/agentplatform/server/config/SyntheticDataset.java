package com.agentplatform.server.config;

import com.agentplatform.marketing.data.SyntheticUser;

import java.util.List;

/** 启动时生成的合成用户数据集（包装类型避免与 Spring 集合注入语义冲突）。 */
public record SyntheticDataset(List<SyntheticUser> users) {

    public SyntheticDataset {
        users = List.copyOf(users);
    }
}
