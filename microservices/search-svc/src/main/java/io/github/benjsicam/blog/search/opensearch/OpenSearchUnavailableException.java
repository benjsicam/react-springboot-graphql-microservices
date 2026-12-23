package io.github.benjsicam.blog.search.opensearch;

/**
 * A cluster that cannot be reached, is overloaded, or has no index yet (it is being created): a failure to retry,
 * rather than a bug, which search-svc's callers see as UNAVAILABLE.
 */
public class OpenSearchUnavailableException extends RuntimeException {

    public OpenSearchUnavailableException(String message, Throwable cause) {
        super("opensearch: unavailable: " + message, cause);
    }

    /** Whether the cluster answered with this status. */
    public boolean hasStatus(int status) {
        return getCause() instanceof OpenSearchStatusException statusException && statusException.getStatus() == status;
    }
}
