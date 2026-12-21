package io.github.benjsicam.blog.data.query;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import io.github.benjsicam.blog.grpc.ErrorMessages;
import io.github.benjsicam.blog.grpc.Timestamps;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;

/**
 * Turns a Prisma-style where input into a JPA predicate, so that the gateway can pass its clients' filters to the
 * services unchanged.
 *
 * <p>The input is an object whose keys are fields or the operators {@code AND}, {@code OR} and {@code NOT}. A field
 * takes a value (equals), {@code null} (is null) or a filter: {@code equals}, {@code in}, {@code notIn}, {@code lt},
 * {@code lte}, {@code gt}, {@code gte}, {@code not}, and for text {@code contains}, {@code startsWith},
 * {@code endsWith} and {@code mode: "insensitive"}. Comparisons follow SQL: {@code not} does not match nulls. Anything
 * else is refused with INVALID_ARGUMENT, so that no input reaches the database unchecked.
 */
public final class WhereTranslator {

    private static final Set<String> COMPARISONS = Set.of("lt", "lte", "gt", "gte");

    private static final Set<String> TEXT_MATCHES = Set.of("contains", "startsWith", "endsWith");

    private final Map<String, Field> fields;

    public WhereTranslator(Collection<Field> fields) {
        Map<String, Field> byName = new LinkedHashMap<>();
        for (Field field : fields) {
            byName.put(field.name(), field);
        }
        this.fields = Map.copyOf(byName);
    }

    /** The field of this name: INVALID_ARGUMENT when the record has none. */
    public Field field(String name) {
        Field field = fields.get(name);
        if (field == null) {
            throw new InvalidQueryException(ErrorMessages.INVALID_QUERY);
        }
        return field;
    }

    public Predicate toPredicate(Map<String, Object> where, Root<?> root, CriteriaBuilder cb) {
        List<Predicate> predicates = new ArrayList<>();
        for (Map.Entry<String, Object> entry : where.entrySet()) {
            Object value = entry.getValue();
            switch (entry.getKey()) {
                case "AND" -> predicates.add(cb.and(toArray(conditions(value, root, cb))));
                case "OR" -> predicates.add(cb.or(toArray(conditions(value, root, cb))));
                // Prisma's NOT: every condition must be false
                case "NOT" -> conditions(value, root, cb).forEach(condition -> predicates.add(cb.not(condition)));
                default -> predicates.add(fieldPredicate(field(entry.getKey()), value, root, cb));
            }
        }
        return cb.and(toArray(predicates));
    }

    /** The conditions of AND, OR or NOT: one where input, or a list of them. */
    private List<Predicate> conditions(Object value, Root<?> root, CriteriaBuilder cb) {
        List<?> inputs = value instanceof List<?> list ? list : List.of(value);
        List<Predicate> predicates = new ArrayList<>();
        for (Object input : inputs) {
            predicates.add(toPredicate(asMap(input), root, cb));
        }
        return predicates;
    }

    private Predicate fieldPredicate(Field field, Object value, Root<?> root, CriteriaBuilder cb) {
        Path<Object> path = root.get(field.name());
        if (value == null) {
            return cb.isNull(path);
        }
        if (value instanceof Map<?, ?> filter) {
            return filterPredicate(field, QueryArgs.toStringKeyed(filter), path, cb);
        }
        return cb.equal(path, convert(field, value));
    }

    private Predicate filterPredicate(Field field, Map<String, Object> filter, Path<Object> path, CriteriaBuilder cb) {
        boolean insensitive = insensitive(field, filter.get("mode"));
        Expression<?> expression = insensitive ? cb.lower(path.as(String.class)) : path;
        List<Predicate> predicates = new ArrayList<>();

        for (Map.Entry<String, Object> entry : filter.entrySet()) {
            String operator = entry.getKey();
            Object value = entry.getValue();

            if (operator.equals("mode")) {
                continue;
            }
            if (operator.equals("equals")) {
                predicates.add(value == null ? cb.isNull(path) : cb.equal(expression, operand(field, value, insensitive)));
            } else if (operator.equals("in") || operator.equals("notIn")) {
                Predicate in = in(field, value, expression, insensitive, cb);
                predicates.add(operator.equals("in") ? in : cb.not(in));
            } else if (COMPARISONS.contains(operator) && field.type() != FieldType.BOOLEAN) {
                predicates.add(compare(cb, expression, operator, operand(field, value, insensitive)));
            } else if (TEXT_MATCHES.contains(operator) && field.type() == FieldType.STRING) {
                predicates.add(like(cb, expression, operator, (String) operand(field, value, insensitive)));
            } else if (operator.equals("not")) {
                predicates.add(not(field, value, path, cb));
            } else {
                throw new InvalidQueryException(ErrorMessages.INVALID_QUERY);
            }
        }
        return cb.and(toArray(predicates));
    }

    private Predicate not(Field field, Object value, Path<Object> path, CriteriaBuilder cb) {
        if (value == null) {
            return cb.isNotNull(path);
        }
        if (value instanceof Map<?, ?> nested) {
            return cb.not(filterPredicate(field, QueryArgs.toStringKeyed(nested), path, cb));
        }
        return cb.not(cb.equal(path, convert(field, value)));
    }

    private Predicate in(Field field, Object value, Expression<?> expression, boolean insensitive, CriteriaBuilder cb) {
        if (!(value instanceof List<?> list)) {
            throw new InvalidQueryException(ErrorMessages.INVALID_QUERY);
        }
        if (list.isEmpty()) {
            // Nothing is in an empty list
            return cb.or();
        }
        CriteriaBuilder.In<Object> in = cb.in(expression);
        for (Object item : list) {
            in.value(operand(field, item, insensitive));
        }
        return in;
    }

    private static boolean insensitive(Field field, Object mode) {
        if (mode == null || "default".equals(mode)) {
            return false;
        }
        if ("insensitive".equals(mode) && field.type() == FieldType.STRING) {
            return true;
        }
        throw new InvalidQueryException(ErrorMessages.INVALID_QUERY);
    }

    private static Object operand(Field field, Object value, boolean insensitive) {
        Object converted = convert(field, value);
        return insensitive ? ((String) converted).toLowerCase(Locale.ROOT) : converted;
    }

    @SuppressWarnings({ "unchecked", "rawtypes" })
    private static Predicate compare(CriteriaBuilder cb, Expression expression, String operator, Object value) {
        Comparable comparable = (Comparable) value;
        return switch (operator) {
            case "lt" -> cb.lessThan(expression, comparable);
            case "lte" -> cb.lessThanOrEqualTo(expression, comparable);
            case "gt" -> cb.greaterThan(expression, comparable);
            default -> cb.greaterThanOrEqualTo(expression, comparable);
        };
    }

    @SuppressWarnings("unchecked")
    private static Predicate like(CriteriaBuilder cb, Expression<?> expression, String operator, String value) {
        String escaped = value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
        String pattern = switch (operator) {
            case "contains" -> "%" + escaped + "%";
            case "startsWith" -> escaped + "%";
            default -> "%" + escaped;
        };
        return cb.like((Expression<String>) expression, pattern, '\\');
    }

    /** A value of the field's type, from its JSON form: INVALID_ARGUMENT when it is not one. */
    public static Object convert(Field field, Object value) {
        try {
            return switch (field.type()) {
                case STRING -> (String) value;
                case UUID -> UUID.fromString((String) value);
                case BOOLEAN -> (Boolean) value;
                case INT -> integer(value);
                case DATE_TIME -> value instanceof Instant instant ? instant : Timestamps.parse((String) value);
            };
        } catch (ClassCastException | IllegalArgumentException exception) {
            throw new InvalidQueryException(ErrorMessages.INVALID_DATA);
        }
    }

    private static Integer integer(Object value) {
        if (value instanceof Integer number) {
            return number;
        }
        if (value instanceof Number number && number.doubleValue() == number.intValue()) {
            return number.intValue();
        }
        throw new IllegalArgumentException("Not an integer: " + value);
    }

    private static Map<String, Object> asMap(Object value) {
        if (value instanceof Map<?, ?> map) {
            return QueryArgs.toStringKeyed(map);
        }
        throw new InvalidQueryException(ErrorMessages.INVALID_QUERY);
    }

    private static Predicate[] toArray(List<Predicate> predicates) {
        return predicates.toArray(new Predicate[0]);
    }
}
