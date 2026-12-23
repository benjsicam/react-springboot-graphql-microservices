package io.github.benjsicam.blog.data.query;

/** The kinds of fields a record has, which decide the filters a where input may use on them. */
public enum FieldType {
    STRING,
    UUID,
    INT,
    BOOLEAN,
    DATE_TIME
}
