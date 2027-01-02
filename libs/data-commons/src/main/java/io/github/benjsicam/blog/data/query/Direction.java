package io.github.benjsicam.blog.data.query;

/** A sort direction, as an orderBy input writes it: asc or desc. */
public enum Direction {
    ASC,
    DESC;

    public Direction reversed() {
        return this == ASC ? DESC : ASC;
    }
}
