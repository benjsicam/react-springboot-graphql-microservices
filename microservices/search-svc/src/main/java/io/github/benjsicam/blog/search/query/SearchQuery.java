package io.github.benjsicam.blog.search.query;

import java.time.Instant;
import java.util.List;

import tools.jackson.databind.JsonNode;

/**
 * A search, checked.
 *
 * @param text the query, trimmed
 * @param types the names of the types to find; every type when empty
 * @param author only what this user wrote, or null
 * @param from only what was created from this time on, or null
 * @param to only what was created before this time, or null
 * @param size the page size
 * @param after the sort values of the last result already read, or null
 * @param viewer the user searching, who finds their own drafts and the comments on them, or null
 */
public record SearchQuery(String text, List<String> types, String author, Instant from, Instant to, SearchOrder sort,
        int size, JsonNode after, String viewer) {
}
