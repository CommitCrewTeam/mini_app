package com.miniecommerce.common.domain;

import java.util.Arrays;
import java.util.List;

/**
 * Optional failure-simulation steps carried with an order; no failure is triggered here.
 */
public enum SagaStepFail {
    PAYMENT, SHIPPING;

    public static List<SagaStepFail> normalize(List<SagaStepFail> steps) {
        return steps == null ? List.of() : steps.stream().map(java.util.Objects::requireNonNull)
                .distinct().sorted().toList();
    }

    public static List<SagaStepFail> fromNames(String[] names) {
        return names == null ? List.of() : normalize(Arrays.stream(names)
                .map(String::trim).map(SagaStepFail::valueOf).toList());
    }

    public static String[] toNames(List<SagaStepFail> steps) {
        return normalize(steps).stream().map(Enum::name).toArray(String[]::new);
    }

    /**
     * CSV cell: PAYMENT, SHIPPING or PAYMENT|SHIPPING; blank means no simulated failure.
     */
    public static List<SagaStepFail> parse(String value) {
        return value == null || value.isBlank() ? List.of() : fromNames(value.split("[|,]", -1));
    }
}
