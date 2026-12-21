package io.github.benjsicam.blog.posts;

import java.util.UUID;

import io.github.benjsicam.blog.data.store.RecordEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.hibernate.annotations.DynamicUpdate;

/**
 * A post. One that is not published is a draft, which only its author may read. An update sets only the columns it
 * changes, so that the search outbox's trigger fires only on changes to what the index keeps.
 */
@Entity
@Table(name = "posts")
@DynamicUpdate
public class PostEntity extends RecordEntity {

    @Column(nullable = false)
    private String title;

    private String body;

    private Boolean published;

    /** The id of the user who wrote it, in users-svc. */
    private UUID author;

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getBody() {
        return body;
    }

    public void setBody(String body) {
        this.body = body;
    }

    public Boolean getPublished() {
        return published;
    }

    public void setPublished(Boolean published) {
        this.published = published;
    }

    public UUID getAuthor() {
        return author;
    }

    public void setAuthor(UUID author) {
        this.author = author;
    }
}
