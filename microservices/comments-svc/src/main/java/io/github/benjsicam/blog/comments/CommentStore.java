package io.github.benjsicam.blog.comments;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.google.protobuf.Message;
import io.github.benjsicam.blog.data.cache.EntityCache;
import io.github.benjsicam.blog.data.query.Field;
import io.github.benjsicam.blog.data.query.FieldType;
import io.github.benjsicam.blog.data.store.RecordStore;
import io.github.benjsicam.blog.data.store.Selection;
import io.github.benjsicam.blog.grpc.Timestamps;
import io.github.benjsicam.blog.proto.comment.Comment;
import io.github.benjsicam.blog.proto.comment.CreateCommentInput;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * The comments. An update changes the text only, as its author edits it: a comment stays on its post and with its
 * author, and its post's visibility is {@link #setPostVisibility}'s to change, for every comment of the post at once.
 */
@Component
public class CommentStore extends RecordStore<CommentEntity, Comment> {

    /** How many comments setPostVisibility looks up, uncaches and updates at a time. */
    public static final int VISIBILITY_BATCH_SIZE = 500;

    static final List<Field> FIELDS = List.of(
            Field.required("id", FieldType.UUID),
            Field.optional("text", FieldType.STRING),
            Field.optional("author", FieldType.UUID),
            Field.optional("post", FieldType.UUID),
            Field.required("postDraft", FieldType.BOOLEAN),
            Field.optional("postAuthor", FieldType.UUID),
            Field.required("createdAt", FieldType.DATE_TIME),
            Field.required("updatedAt", FieldType.DATE_TIME),
            Field.required("version", FieldType.INT));

    public CommentStore(EntityManager entityManager, PlatformTransactionManager transactionManager,
            EntityCache cache) {
        super(CommentEntity.class, "comment", FIELDS, Set.of(), entityManager, transactionManager, cache);
    }

    /** A new comment. An empty text, author, post or post author is none. */
    public Comment create(CreateCommentInput input) {
        CommentEntity comment = new CommentEntity();
        comment.setText(input.getText().isEmpty() ? null : input.getText());
        comment.setAuthor(optionalId(input.getAuthor()));
        comment.setPost(optionalId(input.getPost()));
        comment.setPostDraft(input.getPostDraft());
        comment.setPostAuthor(optionalId(input.getPostAuthor()));
        return create(comment);
    }

    /** Changes the text, when the data sets it. */
    public Comment update(String id, Comment data) {
        return update(id, comment -> {
            if (data.hasText()) {
                comment.setText(data.getText());
            }
        });
    }

    /**
     * Records on every comment of a post whether the post is a draft, and who wrote it, and returns how many comments
     * that changed. Neither their version nor their updatedAt moves: the comments themselves did not change.
     *
     * <p>In batches, each looking its comments up first, so that it uncaches exactly the comments it updates. A
     * comment edited between the lookup and the update keeps its new version and is not updated; the next batch finds
     * it again. Until a batch is not full and updated every comment it found.
     */
    public int setPostVisibility(String post, boolean draft, String author) {
        UUID postId = parseId(post);
        UUID authorId = parseId(author);

        int updated = 0;
        while (true) {
            List<VersionedId> found = transactions.execute(status -> entityManager.createQuery("""
                    SELECT c.id, c.version
                    FROM CommentEntity c
                    WHERE c.post = :post
                      AND (c.postDraft <> :draft OR c.postAuthor IS NULL OR c.postAuthor <> :author)
                    """, VersionedId.class)
                    .setParameter("post", postId)
                    .setParameter("draft", draft)
                    .setParameter("author", authorId)
                    .setMaxResults(VISIBILITY_BATCH_SIZE)
                    .getResultList());
            if (found.isEmpty()) {
                return updated;
            }

            List<String> ids = found.stream().map(comment -> comment.id().toString()).toList();
            int changed = cache.write("comment", ids, () -> transactions.execute(status -> {
                int count = 0;
                for (VersionedId comment : found) {
                    count += entityManager.createQuery("""
                            UPDATE CommentEntity c SET c.postDraft = :draft, c.postAuthor = :author
                            WHERE c.id = :id AND c.version = :version
                            """)
                            .setParameter("draft", draft)
                            .setParameter("author", authorId)
                            .setParameter("id", comment.id())
                            .setParameter("version", comment.version())
                            .executeUpdate();
                }
                return count;
            }));
            updated += changed;

            if (found.size() < VISIBILITY_BATCH_SIZE && changed == found.size()) {
                return updated;
            }
        }
    }

    /** A comment's id, and its version when it was looked up. */
    public record VersionedId(UUID id, int version) {
    }

    @Override
    protected Comment toMessage(CommentEntity comment, Selection selection) {
        Comment.Builder message = Comment.newBuilder().setId(comment.getId().toString());
        if (selection.includes("text") && comment.getText() != null) {
            message.setText(comment.getText());
        }
        if (selection.includes("author") && comment.getAuthor() != null) {
            message.setAuthor(comment.getAuthor().toString());
        }
        if (selection.includes("post") && comment.getPost() != null) {
            message.setPost(comment.getPost().toString());
        }
        if (selection.includes("postDraft")) {
            message.setPostDraft(comment.isPostDraft());
        }
        if (selection.includes("postAuthor") && comment.getPostAuthor() != null) {
            message.setPostAuthor(comment.getPostAuthor().toString());
        }
        if (selection.includes("createdAt")) {
            message.setCreatedAt(Timestamps.format(comment.getCreatedAt()));
        }
        if (selection.includes("updatedAt")) {
            message.setUpdatedAt(Timestamps.format(comment.getUpdatedAt()));
        }
        if (selection.includes("version")) {
            message.setVersion(comment.getVersion());
        }
        return message.build();
    }

    @Override
    protected Message.Builder newMessageBuilder() {
        return Comment.newBuilder();
    }

    @Override
    protected String idOf(Comment comment) {
        return comment.getId();
    }

    private static UUID optionalId(String id) {
        return id.isEmpty() ? null : parseId(id);
    }
}
