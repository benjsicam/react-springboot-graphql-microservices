package io.github.benjsicam.blog.data.query;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.github.benjsicam.blog.grpc.ErrorMessages;
import io.github.benjsicam.blog.proto.commons.Query;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * The arguments of a query, from the {@code commons.Query} message: the fields to return, a Prisma-style where input
 * and orderBy, the page size and a cursor. {@code where} and {@code orderBy} arrive as JSON; they are only checked for
 * shape here, and field by field when the query is built (see {@link WhereTranslator}).
 *
 * @param select the fields to return; every field when empty
 * @param where the filter, as parsed JSON (maps, lists, strings, numbers, booleans and nulls); empty for none
 * @param orderBy the sort, one field per entry
 * @param take the page size; the default page size when 0
 * @param before the cursor to page backward from, or null
 * @param after the cursor to page forward from, or null
 */
public record QueryArgs(List<String> select, Map<String, Object> where, List<Order> orderBy, int take, String before,
        String after) {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    public QueryArgs {
        select = List.copyOf(select);
        where = where == null ? Map.of() : where;
        orderBy = List.copyOf(orderBy);
    }

    /** A query with only a filter. */
    public static QueryArgs where(Map<String, Object> where) {
        return new QueryArgs(List.of(), where, List.of(), 0, null, null);
    }

    public static QueryArgs from(Query query) {
        return new QueryArgs(query.getSelectList(), parseWhere(query.getWhere()), parseOrderBy(query.getOrderBy()),
                query.getTake(), emptyToNull(query.getBefore()), emptyToNull(query.getAfter()));
    }

    /** This query with another filter. */
    public QueryArgs withWhere(Map<String, Object> newWhere) {
        return new QueryArgs(select, newWhere, orderBy, take, before, after);
    }

    /** Parses a JSON-encoded Prisma where input: an object, or nothing. */
    public static Map<String, Object> parseWhere(String json) {
        Object where = parseJson("where", json);
        if (where == null) {
            return Map.of();
        }
        if (!(where instanceof Map<?, ?> map)) {
            throw new InvalidQueryException(ErrorMessages.INVALID_WHERE);
        }
        return toStringKeyed(map);
    }

    /** Parses a JSON-encoded Prisma orderBy input: one {@code {"field": "asc" | "desc"}} object or a list of them. */
    public static List<Order> parseOrderBy(String json) {
        Object orderBy = parseJson("orderBy", json);
        if (orderBy == null) {
            return List.of();
        }
        List<?> entries = orderBy instanceof List<?> list ? list : List.of(orderBy);
        List<Order> orders = new ArrayList<>();
        for (Object entry : entries) {
            if (!(entry instanceof Map<?, ?> map)) {
                throw new InvalidQueryException(ErrorMessages.INVALID_ORDER_BY);
            }
            for (Map.Entry<?, ?> field : map.entrySet()) {
                orders.add(new Order(String.valueOf(field.getKey()), direction(field.getValue())));
            }
        }
        return orders;
    }

    private static Direction direction(Object value) {
        if ("asc".equals(value)) {
            return Direction.ASC;
        }
        if ("desc".equals(value)) {
            return Direction.DESC;
        }
        throw new InvalidQueryException(ErrorMessages.INVALID_QUERY);
    }

    private static Object parseJson(String argument, String json) {
        if (json == null || json.isEmpty()) {
            return null;
        }
        try {
            return JSON.readValue(json, Object.class);
        } catch (JacksonException exception) {
            throw new InvalidQueryException(ErrorMessages.INVALID_JSON.formatted(argument));
        }
    }

    static Map<String, Object> toStringKeyed(Map<?, ?> map) {
        Map<String, Object> result = new LinkedHashMap<>();
        map.forEach((key, value) -> result.put(String.valueOf(key), value));
        return result;
    }

    private static String emptyToNull(String value) {
        return value == null || value.isEmpty() ? null : value;
    }
}
