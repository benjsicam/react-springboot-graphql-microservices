package io.github.benjsicam.blog.comments;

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
 * The comments as the search index keeps them: a comment of a draft is a draft too, which only the post's author
 * finds (see {@link CommentStore#setPostVisibility}).
 */
@Component
public class CommentsSearchSource implements SearchSource {

    private final JdbcClient jdbc;

    private final String schema;

    public CommentsSearchSource(JdbcClient jdbc, DataServiceProperties properties) {
        this.jdbc = jdbc;
        this.schema = properties.schema();
    }

    @Override
    public String table() {
        return "comments";
    }

    @Override
    public Map<UUID, SearchDocument> load(Collection<UUID> ids) {
        List<SearchDocument> found = jdbc.sql("SELECT id, text, author, post, post_draft, post_author, created_at FROM "
                        + schema + ".comments WHERE id IN (:ids)")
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
                .setType(RecordType.RECORD_TYPE_COMMENT)
                .setId(row.getObject("id", UUID.class).toString())
                .setCreatedAt(Timestamps.format(row.getTimestamp("created_at").toInstant()))
                .setDraft(row.getBoolean("post_draft"));
        UUID author = row.getObject("author", UUID.class);
        if (author != null) {
            document.setAuthor(author.toString());
        }
        UUID post = row.getObject("post", UUID.class);
        if (post != null) {
            document.setPost(post.toString());
        }
        UUID postAuthor = row.getObject("post_author", UUID.class);
        if (postAuthor != null) {
            document.setOwner(postAuthor.toString());
        }
        String text = row.getString("text");
        if (text != null) {
            document.setText(text);
        }
        return document.build();
    }
}
