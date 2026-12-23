package io.github.benjsicam.blog.gateway.comments;

import java.util.List;

import io.github.benjsicam.blog.gateway.query.Connection;
import io.github.benjsicam.blog.gateway.query.Edge;
import io.github.benjsicam.blog.gateway.query.PageInfoModel;
import io.github.benjsicam.blog.proto.comment.Comment;
import io.github.benjsicam.blog.proto.comment.FindCommentsPayload;

/**
 * A comment as the schema's Comment type shows it. {@code author} and {@code post} are ids here: CommentsController
 * resolves them. Each comment also records whether its post is a draft, and who wrote the post (see CommentVisibility),
 * which the schema does not show.
 */
public record CommentModel(
        String id,
        String text,
        String author,
        String post,
        boolean postDraft,
        String postAuthor,
        String createdAt,
        String updatedAt,
        int version) {

    public static CommentModel of(Comment comment) {
        return new CommentModel(
                comment.getId(),
                comment.getText(),
                comment.hasAuthor() ? comment.getAuthor() : null,
                comment.hasPost() ? comment.getPost() : null,
                // A comment that does not say is visible
                comment.hasPostDraft() && comment.getPostDraft(),
                comment.hasPostAuthor() ? comment.getPostAuthor() : null,
                comment.getCreatedAt(),
                comment.getUpdatedAt(),
                comment.getVersion());
    }

    /** The same comment, with its post's visibility. */
    public CommentModel withPostDraft(boolean draft) {
        return new CommentModel(id, text, author, post, draft, postAuthor, createdAt, updatedAt, version);
    }

    /** A page of comments, as comments-svc answers it. */
    public static Connection<CommentModel> connection(FindCommentsPayload payload) {
        List<Edge<CommentModel>> edges = payload.getEdgesList().stream()
                .map(edge -> new Edge<>(of(edge.getNode()), edge.getCursor()))
                .toList();
        return new Connection<>(edges, PageInfoModel.of(payload.getPageInfo()));
    }
}
