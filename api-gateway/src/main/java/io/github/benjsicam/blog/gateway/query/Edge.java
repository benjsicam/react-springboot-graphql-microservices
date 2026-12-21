package io.github.benjsicam.blog.gateway.query;

/** An edge of a connection: a record, and the cursor to page from it. */
public record Edge<T>(T node, String cursor) {
}
