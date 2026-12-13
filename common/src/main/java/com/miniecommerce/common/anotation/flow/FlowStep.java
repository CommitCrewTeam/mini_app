package com.miniecommerce.common.anotation.flow;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Describes a business step implemented by a method, including cross-service continuations.
 * The pair (flow, id) identifies a step; next targets refer to IDs in the same flow.
 * This is descriptive metadata only: it does not dispatch calls or enforce execution order.
 * An empty next array means no continuation is documented here, not necessarily flow completion.
 */
@Documented
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface FlowStep {
    String flow();

    String id();

    FlowNext[] next() default {};
}
