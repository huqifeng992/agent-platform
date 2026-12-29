package com.agentplatform.marketing.guard;

import java.util.List;
import java.util.stream.Collectors;

/** 在执行层遇到未通过校验的 DSL 时抛出，用于兜底阻断非法执行。 */
public class SegmentValidationException extends RuntimeException {

    private final List<ValidationError> errors;

    public SegmentValidationException(List<ValidationError> errors) {
        super("圈选 DSL 校验失败: " + errors.stream()
                .map(e -> e.code() + "@" + e.path())
                .collect(Collectors.joining(", ")));
        this.errors = List.copyOf(errors);
    }

    public List<ValidationError> errors() {
        return errors;
    }
}
