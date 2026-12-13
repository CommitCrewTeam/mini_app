package com.miniecommerce.common.saga;

import java.lang.annotation.ElementType;
import java.lang.annotation.Repeatable;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import com.miniecommerce.common.domain.SagaStepFail;

/**
 * Declares a fault-injection rule on a Spring bean class or method. Common auto-configuration
 * registers it for the specified topic/event pair; the annotated method need not be executing
 * when Kafka sends (reactive work may execute later on another thread).
 * MESSAGE_ERROR emits KafkaErrorMessage; consumers can decode it with KafkaReplyMessages.
 * Only Spring-managed KafkaTemplate.send(ProducerRecord) calls are intercepted.
 */
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@Repeatable(SagaFailInjection.Container.class)
public @interface SagaFailInjection {
    SagaStepFail step();

    /**
     * Exact reply topic, with Spring property placeholders supported.
     */
    String topic();

    /**
     * Event type the rule targets; only checked when the record carries an event_type header.
     */
    String eventType();

    /**
     * Existing fields in the reply data to set to failureStatus.
     */
    String[] failureFields() default {"paymentWorkerSagaState"};

    String failureStatus() default "FAILED";

    /**
     * MESSAGE_ERROR sends an async error reply; TIMEOUT withholds the reply.
     */
    SagaFailMode mode() default SagaFailMode.MESSAGE_ERROR;

    /**
     * Optional context included in logs/errors.
     */
    String detail() default "";

    /**
     * Container required by Java for repeatable annotations.
     */
    @Target({ElementType.TYPE, ElementType.METHOD})
    @Retention(RetentionPolicy.RUNTIME)
    @interface Container {
        SagaFailInjection[] value();
    }
}
