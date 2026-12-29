package com.agentplatform.marketing.guard;

import java.util.List;

/** 校验结果：errors 为空即通过。 */
public record ValidationResult(List<ValidationError> errors) {

    public ValidationResult {
        errors = errors == null ? List.of() : List.copyOf(errors);
    }

    public boolean valid() {
        return errors.isEmpty();
    }

    public static ValidationResult ok() {
        return new ValidationResult(List.of());
    }

    public static ValidationResult of(List<ValidationError> errors) {
        return new ValidationResult(errors);
    }
}
