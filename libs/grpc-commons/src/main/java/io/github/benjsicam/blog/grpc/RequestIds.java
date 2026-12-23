package io.github.benjsicam.blog.grpc;

import java.util.UUID;
import java.util.regex.Pattern;

import io.grpc.Metadata;

/**
 * The id that ties together every log line of one request, in every service: the gateway takes it from the client's
 * {@code X-Request-Id} header, or makes one, and sends it to the microservices in the {@code x-request-id} metadata of
 * every gRPC call.
 */
public final class RequestIds {

    /** The HTTP header and the gRPC metadata key that carry the id. */
    public static final String KEY = "x-request-id";

    public static final Metadata.Key<String> METADATA_KEY = Metadata.Key.of(KEY, Metadata.ASCII_STRING_MARSHALLER);

    /** The key of the id in the logging context (MDC), and so in every log line. */
    public static final String MDC_KEY = "requestId";

    // Printable, without spaces, and short: the id comes from another process (in the end, from a client), and goes
    // into every log line of the request
    private static final Pattern VALID = Pattern.compile("^[\\w.:-]{1,128}$");

    private RequestIds() {
    }

    /** The id that came with a request if it is usable, or else a new one. */
    public static String usable(String value) {
        if (value != null && VALID.matcher(value).matches()) {
            return value;
        }
        return UUID.randomUUID().toString();
    }
}
