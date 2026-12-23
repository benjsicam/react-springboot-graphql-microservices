package io.github.benjsicam.blog.mailer;

import java.net.URI;
import java.util.List;

/** The kinds of value a template's field takes. */
public enum FieldType {

    /** Text that is not blank. */
    TEXT,

    /** A link to a web page: a javascript: or data: URL in an email is an attack. */
    URL,

    /** A whole number of minutes, more than 0. */
    MINUTES,

    /** A list of texts, not empty. */
    LIST;

    public boolean isValid(Object value) {
        return switch (this) {
            case TEXT -> isText(value);
            case URL -> isText(value) && isWebUrl((String) value);
            case MINUTES -> (value instanceof Integer || value instanceof Long) && ((Number) value).longValue() > 0;
            case LIST -> value instanceof List<?> list && !list.isEmpty() && list.stream().allMatch(FieldType::isText);
        };
    }

    private static boolean isText(Object value) {
        return value instanceof String text && !text.isBlank();
    }

    private static boolean isWebUrl(String value) {
        try {
            URI uri = new URI(value);
            return ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                    && uri.getHost() != null;
        } catch (java.net.URISyntaxException exception) {
            return false;
        }
    }
}
