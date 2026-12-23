package io.github.benjsicam.blog.search.query;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import io.github.benjsicam.blog.grpc.ServiceException;
import io.github.benjsicam.blog.proto.search.RecordType;
import io.github.benjsicam.blog.proto.search.SearchInput;
import io.github.benjsicam.blog.proto.search.SearchSort;
import io.github.benjsicam.blog.search.SearchErrors;
import tools.jackson.databind.JsonNode;

/** Checks searches. The limits are the same in every implementation of the blog. */
public final class SearchQueries {

    public static final int MAX_QUERY_LENGTH = 200;

    public static final int DEFAULT_PAGE_SIZE = 20;

    public static final int MAX_PAGE_SIZE = 50;

    private static final Pattern UUID = Pattern.compile(
            "^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$", Pattern.CASE_INSENSITIVE);

    private static final Pattern RFC3339 = Pattern.compile(
            "^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(\\.\\d+)?(Z|[+-]\\d{2}:\\d{2})$", Pattern.CASE_INSENSITIVE);

    private SearchQueries() {
    }

    /** A search, checked: INVALID_ARGUMENT, with a message for the user, when it is not one. */
    public static SearchQuery parse(SearchInput input) {
        String text = input.getQuery().strip();
        if (text.isEmpty() || text.codePointCount(0, text.length()) > MAX_QUERY_LENGTH) {
            throw ServiceException.invalidArgument(SearchErrors.INVALID_QUERY);
        }

        List<String> types = new ArrayList<>();
        for (RecordType type : input.getTypesList()) {
            String name = RecordTypes.name(type);
            if (name == null) {
                throw ServiceException.invalidArgument(SearchErrors.INVALID_TYPE);
            }
            types.add(name);
        }

        String author = input.getAuthor();
        if (!author.isEmpty() && !UUID.matcher(author).matches()) {
            throw ServiceException.invalidArgument(SearchErrors.INVALID_AUTHOR);
        }

        Instant from = parseTime(input.getFrom());
        Instant to = parseTime(input.getTo());
        if (from != null && to != null && !from.isBefore(to)) {
            throw ServiceException.invalidArgument(SearchErrors.INVALID_RANGE);
        }

        int size = input.getFirst() == 0 ? DEFAULT_PAGE_SIZE : input.getFirst();
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw ServiceException.invalidArgument(SearchErrors.INVALID_PAGE_SIZE);
        }

        SearchOrder sort = input.getSort() == SearchSort.SEARCH_SORT_NEWEST ? SearchOrder.NEWEST : SearchOrder.RELEVANCE;
        JsonNode after = input.getAfter().isEmpty() ? null : SearchCursors.decode(input.getAfter(), sort);

        return new SearchQuery(text, types, author.isEmpty() ? null : author, from, to, sort, size, after,
                input.getViewer().isEmpty() ? null : input.getViewer());
    }

    private static Instant parseTime(String value) {
        if (value.isEmpty()) {
            return null;
        }
        if (!RFC3339.matcher(value).matches()) {
            throw ServiceException.invalidArgument(SearchErrors.INVALID_DATE);
        }
        try {
            return OffsetDateTime.parse(value.toUpperCase(Locale.ROOT)).toInstant();
        } catch (DateTimeParseException exception) {
            throw ServiceException.invalidArgument(SearchErrors.INVALID_DATE);
        }
    }
}
