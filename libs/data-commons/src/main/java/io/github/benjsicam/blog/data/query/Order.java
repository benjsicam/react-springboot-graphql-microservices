package io.github.benjsicam.blog.data.query;

/** One field of an orderBy, and its direction. */
public record Order(String field, Direction direction) {

    public Order reversed() {
        return new Order(field, direction.reversed());
    }
}
