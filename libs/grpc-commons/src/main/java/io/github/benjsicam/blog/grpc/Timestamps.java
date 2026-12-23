package io.github.benjsicam.blog.grpc;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

/**
 * Times as the services exchange them: ISO 8601 strings in UTC, with milliseconds ({@code 2026-12-21T06:51:00.000Z}),
 * which the gateway's DateTime scalar serves as they are.
 */
public final class Timestamps {

    private static final DateTimeFormatter FORMAT = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSS'Z'")
            .withZone(ZoneOffset.UTC);

    private Timestamps() {
    }

    public static String format(Instant instant) {
        return instant == null ? "" : FORMAT.format(instant);
    }

    /** An ISO 8601 time with an offset, such as 2026-12-21T06:51:00Z or 2026-12-21T14:51:00+08:00. */
    public static Instant parse(String value) {
        try {
            return DateTimeFormatter.ISO_OFFSET_DATE_TIME.parse(value, Instant::from);
        } catch (DateTimeParseException exception) {
            throw new IllegalArgumentException("Not an ISO 8601 date and time: " + value, exception);
        }
    }
}
