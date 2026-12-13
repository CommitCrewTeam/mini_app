package com.miniecommerce.common.anotation.flow;

import java.lang.annotation.Documented;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * A logical continuation, possibly mediated by adapters, listeners or jobs.
 */
@Documented
@Target({})
@Retention(RetentionPolicy.RUNTIME)
public @interface FlowNext {
    String step();

    FlowTransport via();

    /**
     * Human-readable condition; never evaluated as an expression.
     */
    String when() default "";
}
