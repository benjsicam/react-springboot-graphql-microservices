package io.github.benjsicam.blog.search.query;

import io.github.benjsicam.blog.proto.search.RecordType;

/** The names of the record types in the index and in cursors. */
public final class RecordTypes {

    private RecordTypes() {
    }

    /** The name of a type, or null for none. */
    public static String name(RecordType type) {
        return switch (type) {
            case RECORD_TYPE_POST -> "post";
            case RECORD_TYPE_COMMENT -> "comment";
            case RECORD_TYPE_USER -> "user";
            default -> null;
        };
    }

    /** The type of a name: RECORD_TYPE_UNSPECIFIED for none. */
    public static RecordType of(String name) {
        return switch (name) {
            case "post" -> RecordType.RECORD_TYPE_POST;
            case "comment" -> RecordType.RECORD_TYPE_COMMENT;
            case "user" -> RecordType.RECORD_TYPE_USER;
            default -> RecordType.RECORD_TYPE_UNSPECIFIED;
        };
    }
}
