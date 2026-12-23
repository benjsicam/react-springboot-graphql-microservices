package io.github.benjsicam.blog.data.paging;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;

import io.github.benjsicam.blog.data.query.InvalidQueryException;
import io.github.benjsicam.blog.grpc.ErrorMessages;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * The cursors of pages: a record's id in JSON ({@code {"id":"..."}}), base64url-encoded without padding, as every
 * implementation of the blog writes them. Clients treat them as opaque.
 */
public final class Cursors {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private Cursors() {
    }

    public static String encode(String id) {
        String json = JSON.writeValueAsString(Map.of("id", id));
        return Base64.getUrlEncoder().withoutPadding().encodeToString(json.getBytes(StandardCharsets.UTF_8));
    }

    /** The id of a cursor: INVALID_ARGUMENT when it is not a cursor. */
    public static String decode(String cursor) {
        try {
            String json = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
            Object id = JSON.readValue(json, Map.class).get("id");
            if (id instanceof String text && !text.isEmpty()) {
                return text;
            }
        } catch (IllegalArgumentException | JacksonException | ClassCastException exception) {
            // Not base64url, or not the JSON of a cursor: refused below
        }
        throw new InvalidQueryException(ErrorMessages.INVALID_CURSOR);
    }
}
