package io.github.benjsicam.blog.data.paging;

import java.util.List;
import java.util.function.Function;

/** A page of records, Relay style. */
public record Page<T>(List<Edge<T>> edges, PageInfo pageInfo) {

    public Page {
        edges = List.copyOf(edges);
    }

    /** A page of these records, each with the cursor of its id; startCursor and endCursor from the first and last. */
    public static <T> Page<T> of(List<T> records, Function<T, String> idOf, boolean hasNextPage,
            boolean hasPreviousPage) {
        List<Edge<T>> edges = records.stream().map(record -> new Edge<>(record, Cursors.encode(idOf.apply(record))))
                .toList();
        String start = edges.isEmpty() ? "" : edges.get(0).cursor();
        String end = edges.isEmpty() ? "" : edges.get(edges.size() - 1).cursor();
        return new Page<>(edges, new PageInfo(start, end, hasNextPage, hasPreviousPage));
    }

    public <R> Page<R> map(Function<T, R> mapper) {
        List<Edge<R>> mapped = edges.stream().map(edge -> new Edge<>(mapper.apply(edge.node()), edge.cursor()))
                .toList();
        return new Page<>(mapped, pageInfo);
    }
}
