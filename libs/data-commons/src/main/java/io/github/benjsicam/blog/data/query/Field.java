package io.github.benjsicam.blog.data.query;

/**
 * A field of a record that queries may filter, sort and select by: its name (the JPA attribute's, and the proto
 * field's), its type, and whether the database column may hold null.
 */
public record Field(String name, FieldType type, boolean nullable) {

    public static Field required(String name, FieldType type) {
        return new Field(name, type, false);
    }

    public static Field optional(String name, FieldType type) {
        return new Field(name, type, true);
    }
}
