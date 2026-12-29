package com.agentplatform.marketing.engine;

import com.agentplatform.marketing.dsl.Condition;
import com.fasterxml.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Map;

/** 单条条件在用户属性上的求值逻辑。调用前 DSL 必须已通过校验器。 */
final class ConditionEvaluator {

    private ConditionEvaluator() {
    }

    static boolean evaluate(Condition condition, Map<String, Object> attributes) {
        Object actual = attributes.get(condition.tag());
        if (actual == null) {
            return false;
        }
        JsonNode value = condition.value();
        return switch (condition.op()) {
            case EQ -> valuesEqual(actual, value);
            case NEQ -> !valuesEqual(actual, value);
            case IN -> inValues(actual, value);
            case NOT_IN -> !inValues(actual, value);
            case GT -> toDecimal(actual).compareTo(value.decimalValue()) > 0;
            case GTE -> toDecimal(actual).compareTo(value.decimalValue()) >= 0;
            case LT -> toDecimal(actual).compareTo(value.decimalValue()) < 0;
            case LTE -> toDecimal(actual).compareTo(value.decimalValue()) <= 0;
            case BETWEEN -> {
                BigDecimal n = toDecimal(actual);
                yield n.compareTo(value.get(0).decimalValue()) >= 0
                        && n.compareTo(value.get(1).decimalValue()) <= 0;
            }
            case CONTAINS -> containsValue(actual, value.asText());
            case NOT_CONTAINS -> !containsValue(actual, value.asText());
        };
    }

    private static boolean valuesEqual(Object actual, JsonNode expected) {
        if (actual instanceof Number) {
            return toDecimal(actual).compareTo(expected.decimalValue()) == 0;
        }
        if (actual instanceof Boolean b) {
            return b.equals(expected.booleanValue());
        }
        if (actual instanceof String s) {
            return s.equals(expected.asText());
        }
        return false;
    }

    private static boolean inValues(Object actual, JsonNode expectedArray) {
        String text = actual.toString();
        for (JsonNode item : expectedArray) {
            if (text.equals(item.asText())) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsValue(Object actual, String expected) {
        return actual instanceof Collection<?> collection && collection.contains(expected);
    }

    private static BigDecimal toDecimal(Object number) {
        if (number instanceof BigDecimal decimal) {
            return decimal;
        }
        return new BigDecimal(number.toString());
    }
}
