package io.github.benjsicam.blog.data.store;

import java.util.Set;

/**
 * The fields of a record that a call returns: those its {@code select} names, or else every field but the hidden ones
 * (such as a user's password hash), or every field.
 */
public final class Selection {

    private final Set<String> fields;

    private final Set<String> excluded;

    private Selection(Set<String> fields, Set<String> excluded) {
        this.fields = Set.copyOf(fields);
        this.excluded = Set.copyOf(excluded);
    }

    /** Every field. */
    public static Selection all() {
        return new Selection(Set.of(), Set.of());
    }

    /** Every field but these. */
    public static Selection allBut(Set<String> hidden) {
        return new Selection(Set.of(), hidden);
    }

    /** Only these fields, and the id. */
    public static Selection only(Set<String> fields) {
        return new Selection(fields, Set.of());
    }

    public boolean includes(String field) {
        if (field.equals("id")) {
            return true;
        }
        return fields.isEmpty() ? !excluded.contains(field) : fields.contains(field);
    }
}
