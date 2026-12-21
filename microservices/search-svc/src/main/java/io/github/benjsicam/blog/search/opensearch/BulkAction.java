package io.github.benjsicam.blog.search.opensearch;

/**
 * One action of a bulk request, at an external version: a document to index, or, without one, a document to delete.
 *
 * @param id the document's id
 * @param version the change's sequence in its feed: an action older than the indexed document changes nothing
 * @param document the document, or null to delete it
 */
public record BulkAction(String id, long version, Object document) {
}
