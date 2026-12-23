package io.github.benjsicam.blog.gateway.posts;

import java.util.List;
import java.util.Map;

import io.github.benjsicam.blog.gateway.query.Connection;
import io.github.benjsicam.blog.gateway.query.Edge;
import io.github.benjsicam.blog.gateway.query.PageInfoModel;
import io.github.benjsicam.blog.proto.post.FindPostsPayload;
import io.github.benjsicam.blog.proto.post.Post;

/**
 * A post as the schema's Post type shows it. {@code author} is the author's id here: PostsController resolves it into
 * the {@code author: User!} field.
 */
public record PostModel(
        String id,
        String title,
        String body,
        boolean published,
        String author,
        String createdAt,
        String updatedAt,
        int version) {

    public static PostModel of(Post post) {
        return new PostModel(
                post.getId(),
                post.getTitle(),
                // posts-svc keeps an empty body as none, and the schema's body is a String!
                post.hasBody() ? post.getBody() : "",
                post.getPublished(),
                post.hasAuthor() ? post.getAuthor() : null,
                post.getCreatedAt(),
                post.getUpdatedAt(),
                post.getVersion());
    }

    /** The filter of the posts a viewer (or no one signed in) may see: every published post, and their own drafts. */
    public static Map<String, Object> visibleTo(String viewerId) {
        if (viewerId == null) {
            return Map.of("published", true);
        }
        return Map.of("OR", List.of(Map.of("published", true), Map.of("author", viewerId)));
    }

    /** Whether a viewer (or no one signed in) may see the post: a draft only shows to its author. */
    public boolean isVisibleTo(String viewerId) {
        return published || (viewerId != null && viewerId.equals(author));
    }

    /** A page of posts, as posts-svc answers it. */
    public static Connection<PostModel> connection(FindPostsPayload payload) {
        List<Edge<PostModel>> edges = payload.getEdgesList().stream()
                .map(edge -> new Edge<>(of(edge.getNode()), edge.getCursor()))
                .toList();
        return new Connection<>(edges, PageInfoModel.of(payload.getPageInfo()));
    }
}
