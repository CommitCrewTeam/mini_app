package com.miniecommerce.debcred.adapter.outbound.persistence.jpa.support;

import com.miniecommerce.common.exception.AppException;
import com.miniecommerce.common.exception.ErrorCode;
import com.miniecommerce.common.query.Filter;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.data.jpa.domain.Specification;

/** Translates the shared JSON filter model into a JPA Specification for blocking repositories. */
public final class JpaFilterSpecification {

    private JpaFilterSpecification() {
    }

    public static <T> Specification<T> from(List<Filter> filters, Map<String, Class<?>> fieldTypes) {
        if (filters == null || filters.isEmpty()) {
            return (root, query, cb) -> cb.conjunction();
        }
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            for (Filter filter : filters) {
                Class<?> type = fieldTypes.get(filter.field());
                if (type == null) {
                    throw invalid("Unsupported filter field: " + filter.field());
                }
                predicates.add(predicate(cb, root.get(filter.field()), filter, type));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
    }

    @SuppressWarnings({ "unchecked", "rawtypes" })
    private static Predicate predicate(jakarta.persistence.criteria.CriteriaBuilder cb, Path<Object> path,
            Filter filter, Class<?> type) {
        return switch (filter.operator()) {
            case EQ -> cb.equal(path, value(filter.value(), type));
            case NE -> cb.notEqual(path, value(filter.value(), type));
            case GT -> cb.greaterThan(path.as(Comparable.class), (Comparable) value(filter.value(), type));
            case GTE -> cb.greaterThanOrEqualTo(path.as(Comparable.class),
                    (Comparable) value(filter.value(), type));
            case LT -> cb.lessThan(path.as(Comparable.class), (Comparable) value(filter.value(), type));
            case LTE -> cb.lessThanOrEqualTo(path.as(Comparable.class),
                    (Comparable) value(filter.value(), type));
            case CONTAINS -> cb.like(path.as(String.class), "%" + filter.value() + "%");
            case STARTS_WITH -> cb.like(path.as(String.class), filter.value() + "%");
            case ENDS_WITH -> cb.like(path.as(String.class), "%" + filter.value());
            case IN -> cb.in(path).value(values(filter.values(), type));
            case NOT_IN -> cb.in(path).value(values(filter.values(), type)).not();
            case BETWEEN -> cb.between(path.as(Comparable.class),
                    (Comparable) value(filter.values().get(0), type),
                    (Comparable) value(filter.values().get(1), type));
            case IS_NULL -> cb.isNull(path);
            case IS_NOT_NULL -> cb.isNotNull(path);
        };
    }

    private static List<Object> values(List<String> rawValues, Class<?> type) {
        return rawValues.stream().map(raw -> value(raw, type)).toList();
    }

    private static Object value(String raw, Class<?> type) {
        if (raw == null) {
            return null;
        }
        try {
            if (type == Long.class) {
                return Long.valueOf(raw.trim());
            }
            if (type == OffsetDateTime.class) {
                return OffsetDateTime.parse(raw.trim());
            }
            return raw;
        } catch (RuntimeException error) {
            throw invalid("Invalid filter value: " + raw);
        }
    }

    private static AppException invalid(String message) {
        return new AppException(ErrorCode.BAD_REQUEST, message);
    }
}
