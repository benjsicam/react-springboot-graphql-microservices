package io.github.benjsicam.blog.search.index;

import io.github.benjsicam.blog.proto.search.RecordType;

/** The feed of the records of a type. */
public record Feed(RecordType type, FeedClient client) {
}
