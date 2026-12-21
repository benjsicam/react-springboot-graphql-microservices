package io.github.benjsicam.blog.gateway.query;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.github.benjsicam.blog.gateway.graphql.ApiException;
import io.github.benjsicam.blog.gateway.graphql.ErrorMessages;
import io.github.benjsicam.blog.proto.commons.Query;
import tools.jackson.databind.cfg.DateTimeFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Builds the queries that the gateway sends to the microservices: a filter ({@code where}) and an order
 * ({@code orderBy}) as Prisma-style JSON, and a page. The microservices turn them into SQL (see data-commons).
 */
public final class Queries {

    /** The most records one connection field returns. Without first or last, the microservices return 25. */
    public static final int MAX_PAGE_SIZE = 100;

    // Date-times as RFC 3339 strings, which the microservices take
    private static final JsonMapper JSON = JsonMapper.builder()
            .disable(DateTimeFeature.WRITE_DATES_AS_TIMESTAMPS)
            .build();

    private Queries() {
    }

    /** The filter behind the {@code q} argument: a case-insensitive substring match on one field. */
    public static Map<String, Object> search(String field, String q) {
        if (q == null || q.isEmpty()) {
            return null;
        }
        return Map.of(field, Map.of("contains", q, "mode", "insensitive"));
    }

    /**
     * Combines filters with AND, skipping empty ones, and encodes the result for gRPC (null when there is none).
     * Scoping conditions, such as what the viewer may see, stay in force whatever the client's {@code where} says.
     */
    @SafeVarargs
    public static String where(Map<String, ?>... conditions) {
        List<Map<String, ?>> present = new ArrayList<>();
        for (Map<String, ?> condition : conditions) {
            if (condition != null && !condition.isEmpty()) {
                present.add(condition);
            }
        }
        if (present.isEmpty()) {
            return null;
        }
        return json(present.size() == 1 ? present.get(0) : Map.of("AND", present));
    }

    /**
     * Encodes an orderBy list for gRPC. Prisma takes one field per object, so {@code [{name: asc, age: desc}]} becomes
     * {@code [{name: "asc"}, {age: "desc"}]}.
     */
    public static String orderBy(List<Map<String, Object>> orderBy) {
        List<Map<String, Object>> list = new ArrayList<>();
        if (orderBy != null) {
            for (Map<String, Object> order : orderBy) {
                for (Map.Entry<String, Object> entry : order.entrySet()) {
                    if (entry.getValue() != null) {
                        Map<String, Object> single = new LinkedHashMap<>();
                        single.put(entry.getKey(), entry.getValue());
                        list.add(single);
                    }
                }
            }
        }
        return list.isEmpty() ? null : json(list);
    }

    /**
     * Sets the page of a query from the Relay arguments: {@code first} records (after {@code after}), or {@code last}
     * records before {@code before}. Arguments of both directions together, or last without before, are refused
     * rather than ignored.
     */
    public static Query.Builder page(Query.Builder query, ConnectionArgs args) {
        for (Integer size : new Integer[] {args.first(), args.last()}) {
            if (size != null && (size < 1 || size > MAX_PAGE_SIZE)) {
                throw ApiException.userInput(ErrorMessages.pageSizeOutOfRange(MAX_PAGE_SIZE));
            }
        }
        boolean forward = args.first() != null || hasText(args.after());
        boolean backward = args.last() != null || hasText(args.before());
        if ((forward && backward) || (args.last() != null && !hasText(args.before()))) {
            throw ApiException.userInput(ErrorMessages.PAGE_ARGS_MIXED);
        }
        if (hasText(args.after())) {
            query.setAfter(args.after());
        }
        if (hasText(args.before())) {
            query.setBefore(args.before());
        }
        Integer take = hasText(args.before()) ? args.last() : args.first();
        if (take != null) {
            query.setTake(take);
        }
        return query;
    }

    /** The query of a connection field: its scope, search and filter (combined with AND), order and page. */
    @SafeVarargs
    public static Query findMany(ConnectionArgs args, Map<String, ?>... conditions) {
        Query.Builder query = Query.newBuilder();
        String where = where(conditions);
        if (where != null) {
            query.setWhere(where);
        }
        String orderBy = orderBy(args.orderBy());
        if (orderBy != null) {
            query.setOrderBy(orderBy);
        }
        return page(query, args).build();
    }

    /** A query with only a filter, such as a count's. */
    @SafeVarargs
    public static Query filter(Map<String, ?>... conditions) {
        Query.Builder query = Query.newBuilder();
        String where = where(conditions);
        if (where != null) {
            query.setWhere(where);
        }
        return query.build();
    }

    /** A value as JSON. */
    public static String json(Object value) {
        return JSON.writeValueAsString(value);
    }

    private static boolean hasText(String value) {
        return value != null && !value.isEmpty();
    }
}
