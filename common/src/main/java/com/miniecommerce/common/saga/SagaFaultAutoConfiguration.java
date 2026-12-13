package com.miniecommerce.common.saga;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.miniecommerce.common.domain.SagaStepFail;
import com.miniecommerce.common.exception.ErrorCode;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.kafka.clients.producer.ProducerRecord;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.EnableAspectJAutoProxy;
import org.springframework.core.env.Environment;
import org.springframework.util.ReflectionUtils;

/**
 * Kafka fault support is inert until an application bean declares a scoped rule.
 */
@AutoConfiguration
@ConditionalOnClass(name = "org.springframework.kafka.core.KafkaTemplate")
@EnableAspectJAutoProxy(proxyTargetClass = true)
public class SagaFaultAutoConfiguration {
    @Bean
    static SagaFaultRuleRegistry sagaFaultRuleRegistry(Environment environment) {
        return new SagaFaultRuleRegistry(environment);
    }

    @Bean
    SagaKafkaFaultAspect sagaKafkaFaultAspect(SagaFaultRuleRegistry registry, ObjectMapper mapper) {
        return new SagaKafkaFaultAspect(registry, mapper);
    }

    private record Rule(SagaStepFail step,
            SagaFailMode mode,
            String topic,
            String eventType,
            String detail,
            List<String> failureFields,
            String failureStatus) {
    }

    /**
     * Discovers rules on Spring bean classes or methods; no thread-local invocation context is needed.
     */
    static final class SagaFaultRuleRegistry implements BeanPostProcessor {
        private final Environment environment;
        private final List<Rule> rules = new CopyOnWriteArrayList<>();

        private SagaFaultRuleRegistry(Environment environment) {
            this.environment = environment;
        }

        @Override
        public Object postProcessAfterInitialization(Object bean, String beanName) {
            Class<?> type = AopUtils.getTargetClass(bean);
            for (SagaFailInjection annotation : type.getAnnotationsByType(SagaFailInjection.class)) {
                register(annotation);
            }
            ReflectionUtils.doWithMethods(type, method -> {
                for (SagaFailInjection annotation : method.getAnnotationsByType(SagaFailInjection.class)) {
                    register(annotation);
                }
            }, ReflectionUtils.USER_DECLARED_METHODS);
            return bean;
        }

        private synchronized void register(SagaFailInjection annotation) {
            Rule rule = new Rule(annotation.step(), annotation.mode(),
                    environment.resolveRequiredPlaceholders(annotation.topic()), annotation.eventType(),
                    annotation.detail(), List.of(annotation.failureFields()), annotation.failureStatus());
            if (rule.topic().isBlank() || rule.eventType().isBlank()) {
                throw new IllegalArgumentException("Saga failure rules require a topic and eventType");
            }
            for (Rule existing : rules) {
                if (existing.topic().equals(rule.topic()) && existing.eventType().equals(rule.eventType())
                        && existing.step() == rule.step()) {
                    if (!existing.equals(rule)) {
                        throw new IllegalArgumentException("Conflicting saga failure rules: " + rule);
                    }
                    return;
                }
            }
            rules.add(rule);
        }

        private List<Rule> rules() {
            return List.copyOf(rules);
        }
    }

    /**
     * Intercepts Spring-managed KafkaTemplate.send(ProducerRecord), including reactive scheduler calls.
     */
    @Aspect
    static class SagaKafkaFaultAspect {
        private final SagaFaultRuleRegistry registry;
        private final ObjectMapper mapper;

        private SagaKafkaFaultAspect(SagaFaultRuleRegistry registry, ObjectMapper mapper) {
            this.registry = registry;
            this.mapper = mapper;
        }

        @Around("execution(* org.springframework.kafka.core.KafkaTemplate.send(org.apache.kafka.clients.producer.ProducerRecord)) && args(record)")
        public Object send(ProceedingJoinPoint invocation, ProducerRecord<?, ?> record) throws Throwable {
            if (!(record.value() instanceof String payload)) {
                return invocation.proceed();
            }
            // The relay no longer attaches event_type; when present it only narrows matching.
            var header = record.headers().lastHeader("event_type");
            String headerEventType = header == null || header.value() == null
                    ? null : new String(header.value(), StandardCharsets.UTF_8);
            for (var rule : registry.rules()) {
                if (!rule.topic().equals(record.topic())
                        || (headerEventType != null && !rule.eventType().equals(headerEventType))
                        || !SagaFaults.matchesPayload(payload, rule.step())) {
                    continue;
                }
                if (rule.mode() == SagaFailMode.TIMEOUT) {
                    return CompletableFuture.failedFuture(
                            new SagaFaultInjectedException(rule.step(), rule.mode(), rule.detail()));
                }
                ObjectNode data = (ObjectNode) mapper.readTree(payload);
                for (String field : rule.failureFields()) {
                    if (data.has(field)) {
                        data.put(field, rule.failureStatus());
                    }
                }
                String message = rule.detail().isBlank() ? "Injected saga failure: " + rule.step() : rule.detail();
                var error = KafkaErrorMessage.of(ErrorCode.INTERNAL_ERROR, message, rule.step(), data);
                var errorRecord = new ProducerRecord<>(record.topic(), record.partition(), record.timestamp(),
                        record.key(), mapper.writeValueAsString(error), record.headers());
                return invocation.proceed(new Object[]{errorRecord});
            }
            return invocation.proceed();
        }

        /**
         * Local TIMEOUT failure; intentionally not part of the service API.
         */
        private static final class SagaFaultInjectedException extends RuntimeException {
            private SagaFaultInjectedException(SagaStepFail step, SagaFailMode mode, String detail) {
                super("Injected saga failure: step=" + step + ", mode=" + mode
                        + (detail == null || detail.isBlank() ? "" : ", detail=" + detail));
            }
        }
    }
}
