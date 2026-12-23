package io.github.benjsicam.blog.data.store;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Id;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Version;
import org.hibernate.annotations.UuidGenerator;

/**
 * What every record has: a time-ordered id (UUID version 7, so that new records go to the end of the primary key's
 * index), when it was created and last updated, and a version that each update increments (an optimistic lock: two
 * updates that race each other cannot both apply).
 */
@MappedSuperclass
public abstract class RecordEntity {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(nullable = false)
    private int version;

    @PrePersist
    void onCreate() {
        Instant now = now();
        createdAt = now;
        updatedAt = now;
    }

    /** Marks the record as updated now, which also makes the update increment its version. */
    public void touch() {
        updatedAt = now();
    }

    // PostgreSQL keeps microseconds: what the service returns is what it stored
    private static Instant now() {
        return Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    public UUID getId() {
        return id;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public int getVersion() {
        return version;
    }
}
