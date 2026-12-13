package com.miniecommerce.common.anotation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a place that holds a useful lesson or design note for readers of the flow.
 *
 * <p>This is documentation only. It does not change runtime behavior.
 */
@Documented
@Target({ElementType.TYPE, ElementType.FIELD, ElementType.METHOD, ElementType.RECORD_COMPONENT, ElementType.PACKAGE})
@Retention(RetentionPolicy.RUNTIME)
public @interface KeyTakeWay {
    /**
     * Category of the note.
     */
    KeyTakeWayType type() default KeyTakeWayType.PERSISTENCE;

    /**
     * Human-readable note. Keep it short and concrete.
     */
    String message() default "";
}
