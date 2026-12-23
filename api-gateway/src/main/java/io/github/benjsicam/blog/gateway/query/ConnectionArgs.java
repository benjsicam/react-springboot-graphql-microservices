package io.github.benjsicam.blog.gateway.query;

import java.util.List;
import java.util.Map;

/**
 * The arguments of a connection field: a search (q), a filter (where) and an order (orderBy), and the Relay page
 * arguments. The count queries take only q and where.
 */
public record ConnectionArgs(
        String q,
        Map<String, Object> where,
        List<Map<String, Object>> orderBy,
        Integer first,
        Integer last,
        String before,
        String after) {
}
