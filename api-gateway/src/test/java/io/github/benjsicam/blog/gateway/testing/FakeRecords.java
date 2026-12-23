package io.github.benjsicam.blog.gateway.testing;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.function.Function;

import io.github.benjsicam.blog.proto.commons.PageInfo;
import io.github.benjsicam.blog.proto.commons.Query;
import io.grpc.Status;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The records of one fake microservice, in memory, in the order they were created. Filters take the subset of the
 * microservices' where syntax that the gateway sends: equality (null included), equals, in, contains (insensitive),
 * gt, and AND, OR, NOT.
 */
public final class FakeRecords<T> {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final int DEFAULT_TAKE = 25;

    private final Map<String, T> records = new LinkedHashMap<>();

    private final Function<T, Map<String, Object>> fieldsOf;

    FakeRecords(Function<T, Map<String, Object>> fieldsOf) {
        this.fieldsOf = fieldsOf;
    }

    public synchronized void put(String id, T record) {
        records.put(id, record);
    }

    public synchronized T get(String id) {
        T record = records.get(id);
        if (record == null) {
            throw Status.NOT_FOUND.withDescription("Record not found.").asRuntimeException();
        }
        return record;
    }

    public synchronized boolean contains(String id) {
        return records.containsKey(id);
    }

    public synchronized List<T> all() {
        return new ArrayList<>(records.values());
    }

    public synchronized void clear() {
        records.clear();
    }

    public synchronized List<T> find(String where) {
        JsonNode filter = where == null || where.isEmpty() ? null : JSON.readTree(where);
        List<T> found = new ArrayList<>();
        for (T record : records.values()) {
            if (filter == null || matches(fieldsOf.apply(record), filter)) {
                found.add(record);
            }
        }
        return found;
    }

    /** The first page of a query: its take (25 by default), from the start. */
    public synchronized List<T> page(Query query) {
        List<T> found = find(query.getWhere());
        int take = query.getTake() > 0 ? query.getTake() : DEFAULT_TAKE;
        return found.subList(0, Math.min(take, found.size()));
    }

    public synchronized PageInfo pageInfo(Query query, List<String> ids) {
        int total = find(query.getWhere()).size();
        return PageInfo.newBuilder()
                .setStartCursor(ids.isEmpty() ? "" : ids.get(0))
                .setEndCursor(ids.isEmpty() ? "" : ids.get(ids.size() - 1))
                .setHasNextPage(total > ids.size())
                .build();
    }

    public synchronized int delete(String where) {
        List<T> found = find(where);
        records.values().removeAll(found);
        return found.size();
    }

    private static boolean matches(Map<String, Object> record, JsonNode filter) {
        for (String field : filter.propertyNames()) {
            JsonNode condition = filter.get(field);
            boolean matched = switch (field) {
                case "AND" -> all(record, condition);
                case "OR" -> any(record, condition);
                case "NOT" -> !all(record, condition);
                default -> matchesField(record.get(field), condition);
            };
            if (!matched) {
                return false;
            }
        }
        return true;
    }

    private static boolean all(Map<String, Object> record, JsonNode conditions) {
        if (conditions.isObject()) {
            return matches(record, conditions);
        }
        for (JsonNode condition : conditions) {
            if (!matches(record, condition)) {
                return false;
            }
        }
        return true;
    }

    private static boolean any(Map<String, Object> record, JsonNode conditions) {
        for (JsonNode condition : conditions) {
            if (matches(record, condition)) {
                return true;
            }
        }
        return false;
    }

    private static boolean matchesField(Object actual, JsonNode condition) {
        if (!condition.isObject()) {
            return same(actual, condition);
        }
        boolean insensitive = "insensitive".equals(condition.path("mode").asString(""));
        for (String operator : condition.propertyNames()) {
            JsonNode value = condition.get(operator);
            boolean matched = switch (operator) {
                case "equals" -> same(actual, value);
                case "in" -> {
                    boolean found = false;
                    for (JsonNode item : value) {
                        found = found || same(actual, item);
                    }
                    yield found;
                }
                case "contains" -> actual != null && (insensitive
                        ? actual.toString().toLowerCase(Locale.ROOT).contains(value.asString().toLowerCase(Locale.ROOT))
                        : actual.toString().contains(value.asString()));
                case "gt" -> actual != null && actual.toString().compareTo(value.asString()) > 0;
                case "not" -> !matchesField(actual, value);
                case "mode" -> true;
                default -> throw Status.INVALID_ARGUMENT.withDescription("Unknown filter: " + operator)
                        .asRuntimeException();
            };
            if (!matched) {
                return false;
            }
        }
        return true;
    }

    private static boolean same(Object actual, JsonNode expected) {
        if (expected.isNull()) {
            return actual == null;
        }
        return actual != null && actual.toString().equals(expected.asString());
    }
}
