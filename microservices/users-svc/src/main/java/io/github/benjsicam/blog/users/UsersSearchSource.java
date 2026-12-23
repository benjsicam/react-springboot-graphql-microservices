package io.github.benjsicam.blog.users;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import io.github.benjsicam.blog.data.DataServiceProperties;
import io.github.benjsicam.blog.data.feed.SearchSource;
import io.github.benjsicam.blog.grpc.Timestamps;
import io.github.benjsicam.blog.proto.search.RecordType;
import io.github.benjsicam.blog.proto.search.SearchDocument;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * The users as the search index keeps them: by name, never by email, which is theirs alone. Only what the index keeps
 * is read: the email and the password hash never leave the service on the feed.
 */
@Component
public class UsersSearchSource implements SearchSource {

    private final JdbcClient jdbc;

    private final String schema;

    public UsersSearchSource(JdbcClient jdbc, DataServiceProperties properties) {
        this.jdbc = jdbc;
        this.schema = properties.schema();
    }

    @Override
    public String table() {
        return "users";
    }

    @Override
    public Map<UUID, SearchDocument> load(Collection<UUID> ids) {
        List<SearchDocument> found = jdbc.sql("SELECT id, name, created_at FROM " + schema + ".users WHERE id IN (:ids)")
                .param("ids", ids)
                .query((row, number) -> toDocument(row))
                .list();

        Map<UUID, SearchDocument> documents = new LinkedHashMap<>();
        for (SearchDocument document : found) {
            documents.put(UUID.fromString(document.getId()), document);
        }
        return documents;
    }

    private static SearchDocument toDocument(ResultSet row) throws SQLException {
        SearchDocument.Builder document = SearchDocument.newBuilder()
                .setType(RecordType.RECORD_TYPE_USER)
                .setId(row.getObject("id", UUID.class).toString())
                .setCreatedAt(Timestamps.format(row.getTimestamp("created_at").toInstant()))
                .setDraft(false);
        String name = row.getString("name");
        if (name != null) {
            document.setName(name);
        }
        return document.build();
    }
}
