package io.github.benjsicam.blog.gateway.comments;

/** The payload of the mutations that answer a comment. */
public record CommentPayload(CommentModel comment) {
}
