package io.github.benjsicam.blog.search;

/**
 * The messages of the errors that search-svc answers callers with: the gateway shows the INVALID_ARGUMENT ones to
 * users. The same in every implementation of the blog.
 */
public final class SearchErrors {

    public static final String INVALID_QUERY = "The query must be 1 to 200 characters.";

    public static final String INVALID_TYPE = "Unknown record type.";

    public static final String INVALID_AUTHOR = "The author must be a user id.";

    public static final String INVALID_PAGE_SIZE = "The page size must be between 1 and 50.";

    public static final String INVALID_CURSOR = "Invalid cursor.";

    public static final String INVALID_DATE = "from and to must be ISO 8601 dates.";

    public static final String INVALID_RANGE = "from must be before to.";

    public static final String UNAVAILABLE = "Search is unavailable.";

    private SearchErrors() {
    }
}
