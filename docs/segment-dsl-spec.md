# 人群圈选 DSL 规范（v1.0）

DSL 以 JSON 表达，是 Agent 输出与确定性执行层之间唯一的契约。解析器拒绝未知字段，校验器负责业务规则校验，引擎只执行通过校验的 DSL。

## 1. 结构

```json
{
  "version": "1.0",
  "logic": "AND",
  "conditions": [
    {"tag": "user.gender", "op": "EQ", "value": "F"},
    {"tag": "user.city", "op": "IN", "value": ["上海"]},
    {"tag": "behavior.browse_category_30d", "op": "CONTAINS", "value": "母婴"},
    {"tag": "order.paid_order_count_7d", "op": "EQ", "value": 0},
    {"tag": "coupon.claimed_7d", "op": "EQ", "value": 0}
  ],
  "excludes": [
    {"tag": "consent.marketing_opt_out", "op": "EQ", "value": true}
  ],
  "maxReach": 100000
}
```

| 字段 | 必填 | 说明 |
|---|---|---|
| `version` | 是 | 固定 `"1.0"` |
| `logic` | 是 | `AND`（全部满足）或 `OR`（任一满足），作用于 `conditions` |
| `conditions` | 是 | 非空条件列表；全部条件 + excludes 总数上限由 GuardPolicy 控制（默认 20） |
| `excludes` | 否 | 排除条件列表，**OR 语义**：任意一条命中即被排除 |
| `maxReach` | 否 | 触达人数上限，正整数且不超过系统上限（默认 1,000,000）。命中人数超过上限时，`reachCount = maxReach` 且 `capped = true` |
| `value` | 是 | 原始 JSON 值，类型由标签类型与操作符决定 |

## 2. 标签类型与操作符矩阵

| 标签类型 | 允许操作符 | value 形式 |
|---|---|---|
| `ENUM` | `EQ` `NEQ` `IN` `NOT_IN` | 字符串；`IN`/`NOT_IN` 为非空字符串数组 |
| `NUMBER` | `EQ` `NEQ` `GT` `GTE` `LT` `LTE` `BETWEEN` | 数字；`BETWEEN` 为 `[下限, 上限]`（闭区间，下限 ≤ 上限） |
| `BOOLEAN` | `EQ` `NEQ` | `true` / `false` |
| `STRING_SET` | `CONTAINS` `NOT_CONTAINS` | 单个字符串，须在允许取值集合内 |

## 3. 标签目录（合成）

| 标签 | 类型 | 口径 | 允许取值 / 范围 |
|---|---|---|---|
| `user.gender` | ENUM | 性别 | F / M / UNKNOWN |
| `user.city` | ENUM | 常驻城市 | 上海 北京 广州 深圳 杭州 成都 武汉 南京 西安 重庆 |
| `user.age` | NUMBER | 年龄（周岁） | 18 ~ 65 |
| `user.member_level` | ENUM | 会员等级 | NORMAL / SILVER / GOLD / PLATINUM |
| `user.register_days` | NUMBER | 注册距今天数 | 0 ~ 3650 |
| `behavior.browse_category_30d` | STRING_SET | 近30天浏览品类集合 | 母婴 美妆 数码 服饰 食品 家居 |
| `behavior.last_active_days` | NUMBER | 最近活跃距今天数 | 0 ~ 365 |
| `order.paid_order_count_7d` | NUMBER | 近7天已支付订单数 | 0 ~ 100 |
| `order.paid_amount_90d` | NUMBER | 近90天已支付金额（元） | 0 ~ 1,000,000 |
| `coupon.claimed_7d` | NUMBER | 近7天领券张数 | 0 ~ 100 |
| `loyalty.points` | NUMBER | 可用积分 | 0 ~ 1,000,000 |
| `app.installed` | BOOLEAN | 是否安装 App | true / false |
| `consent.marketing_opt_out` | BOOLEAN | 是否退订营销（true=应排除） | true / false |
| `risk.blacklist` | BOOLEAN | 风控黑名单（**敏感，不可圈选**） | — |

## 4. 校验规则

1. `version` 必须为 `1.0`；`logic` 必填；`conditions` 非空。
2. 标签必须存在；`queryable=false` 的标签拒绝；**同一标签在 conditions 与 excludes 中总共只能出现一次**（`DUPLICATE_TAG`），避免自相矛盾的条件。
3. 操作符必须在标签类型的允许矩阵内。
4. 取值必须匹配类型：枚举/集合值必须在允许列表内；数值必须在标签范围内；`BETWEEN` 必须是两个数字且下限 ≤ 上限。
5. `maxReach` 若提供，必须为正整数且不超过系统上限。
6. 所有错误一次性收集返回，不短路，便于结构化回传模型或人工。

### 错误码

| 错误码 | 含义 |
|---|---|
| `INVALID_DSL` | DSL 为 null |
| `INVALID_VERSION` | 不支持的版本 |
| `INVALID_LOGIC` | logic 缺失 |
| `EMPTY_CONDITIONS` | conditions 为空 |
| `TOO_MANY_CONDITIONS` | 条件总数超上限 |
| `INVALID_CONDITION` | 条件项为 null |
| `UNKNOWN_TAG` | 标签名缺失或不存在 |
| `TAG_NOT_QUERYABLE` | 标签禁止用于营销圈选 |
| `DUPLICATE_TAG` | 标签重复出现 |
| `INVALID_OPERATOR` | 操作符为空或与标签类型不兼容 |
| `INVALID_VALUE` | 取值缺失、JSON 类型错误、数组结构错误、区间非法 |
| `VALUE_NOT_ALLOWED` | 枚举/集合取值不在允许列表内 |
| `NUMBER_OUT_OF_RANGE` | 数值超出标签 min/max |
| `INVALID_MAX_REACH` | maxReach ≤ 0 |
| `MAX_REACH_EXCEEDED` | maxReach 超过系统上限 |

## 5. 解析层行为

- 未知字段直接拒绝（`FAIL_ON_UNKNOWN_PROPERTIES`），抛出 `DslParseException`（语法错误、非法操作符枚举等）。
- 解析只处理语法与结构，业务校验统一由 `SegmentValidator` 完成。
- `SegmentDslParser.toJson` 用于日志、diff 与评测比对。

## 6. 执行层行为

- `SegmentEngine` 执行前强制调用校验器，非法 DSL 抛出 `SegmentValidationException`，不会产生任何试算结果。
- 组合规则：`conditions` 按 `logic` 组合；`excludes` 任意命中即排除。
- 试算结果包含：`totalUsers`、`matchedCount`、`reachCount`（受 maxReach 截断）、`capped`、`sample`（命中样本，最多 sampleSize 条）。
- 样本总是取自命中集合，与截断无关。
