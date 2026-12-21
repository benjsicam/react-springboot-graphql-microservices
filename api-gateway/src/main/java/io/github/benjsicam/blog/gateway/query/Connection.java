package io.github.benjsicam.blog.gateway.query;

import java.util.List;

/** A page of records, as the Relay connection types of the schema (UsersConnection, PostsConnection...) show it. */
public record Connection<T>(List<Edge<T>> edges, PageInfoModel pageInfo) {
}
