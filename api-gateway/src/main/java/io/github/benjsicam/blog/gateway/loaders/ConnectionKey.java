package io.github.benjsicam.blog.gateway.loaders;

import io.github.benjsicam.blog.proto.commons.Query;

/**
 * What a connection loader loads: the page of one parent (such as the posts of one author) for a query. The parents
 * of a batch that share a query take one findManyBatch call.
 */
public record ConnectionKey(String parent, Query query) {
}
