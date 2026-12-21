package io.github.benjsicam.blog.search.opensearch;

/**
 * An answer of OpenSearch with an error status. Only the error's type is kept, not its reason, which can quote a query
 * or a document: users' words.
 */
public class OpenSearchStatusException extends RuntimeException {

    private final int status;

    private final String type;

    public OpenSearchStatusException(int status, String type) {
        super("opensearch: status " + status + ": " + type);
        this.status = status;
        this.type = type;
    }

    public int getStatus() {
        return status;
    }

    public String getType() {
        return type;
    }
}
