package io.github.benjsicam.blog.grpc;

/** The messages of the errors the services answer callers with: the gateway shows the client's mistakes to users. */
public final class ErrorMessages {

    public static final String BATCH_TOO_LARGE = "A batch takes at most %d values.";
    public static final String CACHE_UNAVAILABLE = "The cache is unavailable.";
    public static final String CONFLICTING_CHANGE = "Conflicting change. Try again.";
    public static final String FIELD_REQUIRED = "The field argument is required.";
    public static final String INTERNAL_ERROR = "Internal error.";
    public static final String INVALID_CURSOR = "Invalid cursor.";
    public static final String INVALID_DATA = "Invalid data.";
    public static final String INVALID_JSON = "The %s argument is not valid JSON.";
    public static final String INVALID_ORDER_BY = "The orderBy argument must be an object or a list of objects.";
    public static final String INVALID_QUERY = "Invalid query.";
    public static final String INVALID_WHERE = "The where argument must be an object.";
    public static final String NOT_ALLOWED = "Not allowed.";
    public static final String RECORD_EXISTS = "Record already exists.";
    public static final String RECORD_NOT_FOUND = "Record not found.";
    public static final String RELATED_RECORD_MISSING = "A related record does not exist.";
    public static final String SERVICE_UNAVAILABLE = "Service unavailable.";
    public static final String WHERE_REQUIRED = "A where argument is required.";

    private ErrorMessages() {
    }
}
