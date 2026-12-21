package io.github.benjsicam.blog.gateway.web;

import java.util.UUID;
import java.util.regex.Pattern;

/**
 * The id that ties together every log line of one request, in every service. The gateway takes it from the client's
 * (or the proxy's) {@code X-Request-Id} header if it is usable, or makes one; it answers it in the response's
 * {@code X-Request-Id} header and sends it to the microservices in the {@code x-request-id} metadata of every call.
 */
public final class RequestIds {

    /** The HTTP header, and the gRPC metadata key, that carry the id. */
    public static final String HEADER = "X-Request-Id";

    /** The key of the id in the logging context (MDC), and so in every log line. */
    public static final String MDC_KEY = "requestId";

    // Printable, without spaces, and short: the id comes from a client, and goes into every log line of the request
    private static final Pattern VALID = Pattern.compile("^[\\w.:-]{1,128}$");

    private RequestIds() {
    }

    /** The id that came with a request if it is usable, or else a new one. */
    public static String usable(String value) {
        if (value != null && VALID.matcher(value).matches()) {
            return value;
        }
        return newId();
    }

    public static String newId() {
        return UUID.randomUUID().toString();
    }
}
