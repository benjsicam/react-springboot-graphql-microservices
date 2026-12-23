package io.github.benjsicam.blog.search.index;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.benjsicam.blog.proto.search.SearchDocument;
import io.github.benjsicam.blog.search.query.RecordTypes;
import io.github.benjsicam.blog.search.query.SearchRequests;

/**
 * A record as the index keeps it (see search/index.json). Empty fields are left out.
 *
 * @param key the document's id: ids are unique per type only (see {@link #documentId})
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record IndexedDocument(String type, String id, String key, String author, String post, String owner,
        boolean draft, String createdAt, String title, String body, String text, String name) {

    /** The id of a record's document. */
    public static String documentId(String typeName, String id) {
        return typeName + ":" + id;
    }

    public static IndexedDocument of(SearchDocument source) {
        String type = RecordTypes.name(source.getType());
        return new IndexedDocument(
                type,
                source.getId(),
                documentId(type, source.getId()),
                emptyToNull(source.getAuthor()),
                emptyToNull(source.getPost()),
                emptyToNull(source.getOwner()),
                source.getDraft(),
                emptyToNull(source.getCreatedAt()),
                clean(source.getTitle()),
                clean(source.getBody()),
                clean(source.getText()),
                clean(source.getName()));
    }

    /**
     * A text without the characters that wrap a match in a highlight, so that a record's own text cannot fake one.
     */
    private static String clean(String text) {
        String cleaned = text.replace(SearchRequests.HIGHLIGHT_PRE_TAG, " ")
                .replace(SearchRequests.HIGHLIGHT_POST_TAG, " ");
        return emptyToNull(cleaned);
    }

    private static String emptyToNull(String value) {
        return value.isEmpty() ? null : value;
    }
}
