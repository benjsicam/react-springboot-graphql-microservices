package io.github.benjsicam.blog.comments;

import java.util.UUID;

import io.github.benjsicam.blog.data.store.RecordEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.hibernate.annotations.DynamicUpdate;

/**
 * A comment on a post. It records whether its post is a draft, and who wrote the post: the comments of a draft are
 * the post's author's alone to read. An update sets only the columns it changes, so that the search outbox's trigger
 * fires only on changes to what the index keeps.
 */
@Entity
@Table(name = "comments")
@DynamicUpdate
public class CommentEntity extends RecordEntity {

    private String text;

    /** The id of the user who wrote it, in users-svc. */
    private UUID author;

    /** The id of the post it is on, in posts-svc. */
    private UUID post;

    @Column(name = "post_draft", nullable = false)
    private boolean postDraft;

    @Column(name = "post_author")
    private UUID postAuthor;

    public String getText() {
        return text;
    }

    public void setText(String text) {
        this.text = text;
    }

    public UUID getAuthor() {
        return author;
    }

    public void setAuthor(UUID author) {
        this.author = author;
    }

    public UUID getPost() {
        return post;
    }

    public void setPost(UUID post) {
        this.post = post;
    }

    public boolean isPostDraft() {
        return postDraft;
    }

    public void setPostDraft(boolean postDraft) {
        this.postDraft = postDraft;
    }

    public UUID getPostAuthor() {
        return postAuthor;
    }

    public void setPostAuthor(UUID postAuthor) {
        this.postAuthor = postAuthor;
    }
}
