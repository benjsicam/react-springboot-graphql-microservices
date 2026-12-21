package io.github.benjsicam.blog.gateway.graphql;

import java.util.Map;

/**
 * An error that clients see as it is: its message, and its code in {@code extensions.code}. Anything else that a
 * resolver throws is unexpected, and masked (see {@link ApiExceptionResolver}).
 */
public class ApiException extends RuntimeException {

    private final ErrorCode code;

    private final Map<String, Object> extensions;

    public ApiException(ErrorCode code, String message) {
        this(code, message, Map.of());
    }

    public ApiException(ErrorCode code, String message, Map<String, Object> extensions) {
        super(message, null, false, false);
        this.code = code;
        this.extensions = Map.copyOf(extensions);
    }

    /** An error caused by what the client sent. */
    public static ApiException userInput(String message) {
        return new ApiException(ErrorCode.BAD_USER_INPUT, message);
    }

    /** A record that does not exist, or that the viewer may not see, as the microservices' NOT_FOUND shows it. */
    public static ApiException notFound() {
        return new ApiException(ErrorCode.NOT_FOUND, ErrorMessages.RECORD_NOT_FOUND);
    }

    /** A request without a valid access (or refresh) token, for an operation that needs one. */
    public static ApiException unauthenticated() {
        return new ApiException(ErrorCode.UNAUTHENTICATED, ErrorMessages.UNAUTHORIZED);
    }

    /**
     * A request over a rate limit. It is the same whichever limit was hit, and whether or not the account exists. The
     * HTTP status is 429, with Retry-After (see GraphQlHttpConfiguration).
     */
    public static ApiException tooManyRequests(long retryAfterSeconds) {
        return new ApiException(ErrorCode.TOO_MANY_REQUESTS, ErrorMessages.TOO_MANY_ATTEMPTS,
                Map.of("retryAfter", retryAfterSeconds));
    }

    public ErrorCode code() {
        return code;
    }

    public Map<String, Object> extensions() {
        return extensions;
    }
}
