package io.github.benjsicam.blog.posts;

import java.util.List;
import java.util.Set;

import com.google.protobuf.Message;
import io.github.benjsicam.blog.data.cache.EntityCache;
import io.github.benjsicam.blog.data.query.Field;
import io.github.benjsicam.blog.data.query.FieldType;
import io.github.benjsicam.blog.data.store.RecordStore;
import io.github.benjsicam.blog.data.store.Selection;
import io.github.benjsicam.blog.grpc.Timestamps;
import io.github.benjsicam.blog.proto.post.CreatePostInput;
import io.github.benjsicam.blog.proto.post.Post;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;

/** The posts. */
@Component
public class PostStore extends RecordStore<PostEntity, Post> {

    static final List<Field> FIELDS = List.of(
            Field.required("id", FieldType.UUID),
            Field.required("title", FieldType.STRING),
            Field.optional("body", FieldType.STRING),
            Field.optional("published", FieldType.BOOLEAN),
            Field.optional("author", FieldType.UUID),
            Field.required("createdAt", FieldType.DATE_TIME),
            Field.required("updatedAt", FieldType.DATE_TIME),
            Field.required("version", FieldType.INT));

    public PostStore(EntityManager entityManager, PlatformTransactionManager transactionManager, EntityCache cache) {
        super(PostEntity.class, "post", FIELDS, Set.of(), entityManager, transactionManager, cache);
    }

    /** A new post. An empty body or author is none. */
    public Post create(CreatePostInput input) {
        PostEntity post = new PostEntity();
        post.setTitle(input.getTitle());
        post.setBody(emptyToNull(input.getBody()));
        post.setPublished(input.getPublished());
        if (!input.getAuthor().isEmpty()) {
            post.setAuthor(parseId(input.getAuthor()));
        }
        return create(post);
    }

    /** Changes the fields that the data sets, and leaves the others as they are. */
    public Post update(String id, Post data) {
        return update(id, post -> {
            if (data.hasTitle()) {
                post.setTitle(data.getTitle());
            }
            if (data.hasBody()) {
                post.setBody(data.getBody());
            }
            if (data.hasPublished()) {
                post.setPublished(data.getPublished());
            }
            if (data.hasAuthor()) {
                post.setAuthor(parseId(data.getAuthor()));
            }
        });
    }

    @Override
    protected Post toMessage(PostEntity post, Selection selection) {
        Post.Builder message = Post.newBuilder().setId(post.getId().toString());
        if (selection.includes("title") && post.getTitle() != null) {
            message.setTitle(post.getTitle());
        }
        if (selection.includes("body") && post.getBody() != null) {
            message.setBody(post.getBody());
        }
        if (selection.includes("published") && post.getPublished() != null) {
            message.setPublished(post.getPublished());
        }
        if (selection.includes("author") && post.getAuthor() != null) {
            message.setAuthor(post.getAuthor().toString());
        }
        if (selection.includes("createdAt")) {
            message.setCreatedAt(Timestamps.format(post.getCreatedAt()));
        }
        if (selection.includes("updatedAt")) {
            message.setUpdatedAt(Timestamps.format(post.getUpdatedAt()));
        }
        if (selection.includes("version")) {
            message.setVersion(post.getVersion());
        }
        return message.build();
    }

    @Override
    protected Message.Builder newMessageBuilder() {
        return Post.newBuilder();
    }

    @Override
    protected String idOf(Post post) {
        return post.getId();
    }

    private static String emptyToNull(String value) {
        return value.isEmpty() ? null : value;
    }
}
