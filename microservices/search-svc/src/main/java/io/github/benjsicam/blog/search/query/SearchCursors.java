package io.github.benjsicam.blog.search.query;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.regex.Pattern;

import io.github.benjsicam.blog.grpc.ServiceException;
import io.github.benjsicam.blog.search.SearchErrors;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Where a page of results ends: the sort values of its last hit, under the order they were sorted by, as base64url
 * JSON ({@code {"s":"relevance","a":[score, date, key]}}). The same in every implementation of the blog.
 */
public final class SearchCursors {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final Pattern BASE64URL = Pattern.compile("^[A-Za-z0-9_-]+$");

    private SearchCursors() {
    }

    public static String encode(SearchOrder sort, JsonNode sortValues) {
        ObjectNode cursor = JSON.createObjectNode();
        cursor.put("s", sort.cursorName());
        cursor.set("a", sortValues == null ? JSON.createArrayNode() : sortValues);
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(JSON.writeValueAsString(cursor).getBytes(StandardCharsets.UTF_8));
    }

    /**
     * The sort values of a cursor of this order: numbers (a score and a date, or a date), then the record's key.
     * INVALID_ARGUMENT for anything else.
     */
    public static JsonNode decode(String token, SearchOrder sort) {
        JsonNode cursor;
        try {
            if (!BASE64URL.matcher(token).matches()) {
                throw invalid();
            }
            cursor = JSON.readTree(new String(Base64.getUrlDecoder().decode(token), StandardCharsets.UTF_8));
        } catch (JacksonException | IllegalArgumentException exception) {
            throw invalid();
        }

        JsonNode after = cursor.path("a");
        if (!sort.cursorName().equals(cursor.path("s").asString(null)) || !after.isArray()
                || after.size() != sort.numbers() + 1) {
            throw invalid();
        }
        for (int i = 0; i < after.size(); i++) {
            boolean valid = i < sort.numbers() ? after.get(i).isNumber() : after.get(i).isString();
            if (!valid) {
                throw invalid();
            }
        }
        return after;
    }

    private static ServiceException invalid() {
        return ServiceException.invalidArgument(SearchErrors.INVALID_CURSOR);
    }
}
