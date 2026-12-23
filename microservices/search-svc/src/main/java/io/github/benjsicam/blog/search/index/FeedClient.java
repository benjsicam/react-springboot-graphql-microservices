package io.github.benjsicam.blog.search.index;

import java.util.List;

import io.github.benjsicam.blog.proto.search.SearchChange;

/** The search feed of a service whose records are searchable (search.SearchFeedService). */
public interface FeedClient {

    /** The oldest changes not yet acknowledged, at most pageSize of them. */
    List<SearchChange> listChanges(int pageSize);

    /** Takes these changes off the feed. */
    void ackChanges(List<Long> sequences);

    /** Queues a change for every record, and returns the sequence of the last one: 0 when there are none. */
    long queueReindex();
}
