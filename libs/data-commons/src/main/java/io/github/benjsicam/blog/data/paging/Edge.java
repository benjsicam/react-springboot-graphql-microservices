package io.github.benjsicam.blog.data.paging;

/** A record of a page, with the cursor that pages from it. */
public record Edge<T>(T node, String cursor) {
}
