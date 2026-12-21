package io.github.benjsicam.blog.gateway.comments;

import java.util.List;
import java.util.Map;

/**
 * The comments of a draft are its author's alone to read, as the draft is. Each comment records whether its post is a
 * draft and who wrote it (see comments-svc's setPostVisibility), so that every list, count and lookup can filter on
 * it.
 */
public final class CommentVisibility {

    private CommentVisibility() {
    }

    /**
     * The filter of the comments someone may read (in comments-svc's field names): those of published posts, and
     * those of their own drafts.
     */
    public static Map<String, Object> commentsVisibleTo(String viewerId) {
        if (viewerId == null) {
            return Map.of("postDraft", false);
        }
        return Map.of("OR", List.of(Map.of("postDraft", false), Map.of("postAuthor", viewerId)));
    }

    /** Whether someone may read a comment. */
    public static boolean isVisibleTo(CommentModel comment, String viewerId) {
        return !comment.postDraft() || (viewerId != null && viewerId.equals(comment.postAuthor()));
    }
}
