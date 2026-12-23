package io.github.benjsicam.blog.data.feed;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * The changes to a service's searchable records that the search index has yet to take. A trigger on the table queues
 * the id of every record that changes in {@code search_outbox}, in the change's own transaction (see the migration
 * search_outbox): a change that commits is queued, and one that rolls back is not, so the index misses nothing even
 * when search-svc, OpenSearch or the network fails.
 *
 * <p>Every statement names the schema of its tables, rather than rely on the connection's search_path, which
 * PgBouncer's transaction pooling does not keep.
 */
public class SearchOutbox {

    private static final Pattern IDENTIFIER = Pattern.compile("^[a-z_][a-z0-9_]*$");

    private final JdbcClient jdbc;

    private final String schema;

    public SearchOutbox(JdbcClient jdbc, String schema) {
        if (!IDENTIFIER.matcher(schema).matches()) {
            throw new IllegalArgumentException("Not a schema name: " + schema);
        }
        this.jdbc = jdbc;
        this.schema = schema;
    }

    /** A queued change: its place in the feed, and the record that changed. */
    public record QueuedChange(long sequence, UUID record) {
    }

    /** The oldest changes, in the order they were queued. */
    public List<QueuedChange> oldest(int limit) {
        return jdbc.sql("SELECT seq, record FROM " + qualified("search_outbox") + " ORDER BY seq LIMIT :limit")
                .param("limit", limit)
                .query((row, number) -> new QueuedChange(row.getLong("seq"), row.getObject("record", UUID.class)))
                .list();
    }

    /**
     * Takes these changes off the queue. They are named one by one, not "up to" the last one: a transaction that took
     * an earlier sequence but committed later is still to be indexed.
     */
    public void acknowledge(Collection<Long> sequences) {
        if (sequences.isEmpty()) {
            return;
        }
        jdbc.sql("DELETE FROM " + qualified("search_outbox") + " WHERE seq IN (:sequences)")
                .param("sequences", sequences)
                .update();
    }

    /**
     * Queues a change for every record of a table, in one statement, so that a new index gets every record that
     * exists, and every change made since through the trigger. Returns the sequence of the last change queued, 0 when
     * there are none.
     */
    public long queueAll(String table) {
        if (!IDENTIFIER.matcher(table).matches()) {
            throw new IllegalArgumentException("Not a table name: " + table);
        }
        return jdbc.sql("""
                WITH queued AS (
                    INSERT INTO %s (record) SELECT id FROM %s ORDER BY created_at RETURNING seq
                )
                SELECT coalesce(max(seq), 0) FROM queued
                """.formatted(qualified("search_outbox"), qualified(table)))
                .query(Long.class)
                .single();
    }

    private String qualified(String table) {
        return schema + "." + table;
    }
}
