package io.github.benjsicam.blog.gateway.graphql;

/**
 * The limits of the fields a client writes. They are the same in every implementation of this API, and are checked
 * here, at the edge, before any service is called. Lengths count characters (code points), not UTF-16 units.
 */
public final class InputLimits {

    public static final int NAME_MAX_LENGTH = 100;
    /** The longest address SMTP delivers. */
    public static final int EMAIL_MAX_LENGTH = 254;
    public static final int AGE_MAX = 150;
    public static final int TITLE_MAX_LENGTH = 200;
    public static final int BODY_MAX_LENGTH = 20000;
    public static final int COMMENT_MAX_LENGTH = 2000;
    public static final int SEARCH_QUERY_MAX_LENGTH = 200;
    /** bcrypt reads 72 bytes at most: a longer password is refused, rather than cut short silently. */
    public static final int MAX_PASSWORD_BYTES = 72;

    private InputLimits() {
    }

    /** Refuses a text field (when it is given) longer than max characters. */
    public static void checkLength(String field, String value, int max) {
        checkLength(field, value, 0, max);
    }

    /** Refuses a text field (when it is given) shorter than min or longer than max characters. */
    public static void checkLength(String field, String value, int min, int max) {
        if (value == null) {
            return;
        }
        int length = value.codePointCount(0, value.length());
        if (length < min || length > max) {
            String message = min > 0
                    ? field + " must be " + min + " to " + max + " characters."
                    : field + " must be at most " + max + " characters.";
            throw ApiException.userInput(message);
        }
    }

    /** Refuses an age (when it is given) over AGE_MAX; the UnsignedInt scalar already refuses a negative one. */
    public static void checkAge(Integer age) {
        if (age != null && age > AGE_MAX) {
            throw ApiException.userInput("age must be at most " + AGE_MAX + ".");
        }
    }
}
