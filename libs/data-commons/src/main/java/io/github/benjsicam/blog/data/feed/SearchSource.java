package io.github.benjsicam.blog.data.feed;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

import io.github.benjsicam.blog.proto.search.SearchDocument;

/** A table whose records are searchable, and how the search index keeps them. */
public interface SearchSource {

    /** The table's name, in the service's schema. */
    String table();

    /**
     * The documents of the records of these ids that exist, by id. Read from the database, never from the cache, which
     * may lag behind it.
     */
    Map<UUID, SearchDocument> load(Collection<UUID> ids);
}
