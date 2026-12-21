package io.github.benjsicam.blog.users;

import java.util.List;
import java.util.Set;

import com.google.protobuf.Message;
import io.github.benjsicam.blog.data.cache.EntityCache;
import io.github.benjsicam.blog.data.query.Field;
import io.github.benjsicam.blog.data.query.FieldType;
import io.github.benjsicam.blog.data.store.RecordStore;
import io.github.benjsicam.blog.data.store.Selection;
import io.github.benjsicam.blog.grpc.Timestamps;
import io.github.benjsicam.blog.proto.user.CreateUserInput;
import io.github.benjsicam.blog.proto.user.User;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * The users. The password hash is never cached: findUnique and findMany, which read through the cache, leave it out.
 * Signing in and checking the current password ask for it with findFirst, from the database.
 */
@Component
public class UserStore extends RecordStore<UserEntity, User> {

    static final List<Field> FIELDS = List.of(
            Field.required("id", FieldType.UUID),
            Field.optional("name", FieldType.STRING),
            Field.optional("email", FieldType.STRING),
            Field.optional("password", FieldType.STRING),
            Field.optional("age", FieldType.INT),
            Field.required("createdAt", FieldType.DATE_TIME),
            Field.required("updatedAt", FieldType.DATE_TIME),
            Field.required("version", FieldType.INT));

    static final Set<String> HIDDEN_FIELDS = Set.of("password");

    public UserStore(EntityManager entityManager, PlatformTransactionManager transactionManager, EntityCache cache) {
        super(UserEntity.class, "user", FIELDS, HIDDEN_FIELDS, entityManager, transactionManager, cache);
    }

    public User create(CreateUserInput input) {
        UserEntity user = new UserEntity();
        user.setName(input.getName());
        user.setEmail(input.getEmail());
        user.setPassword(input.getPassword());
        if (input.hasAge()) {
            user.setAge(input.getAge());
        }
        return create(user);
    }

    /** Changes the fields that the data sets, and leaves the others as they are. */
    public User update(String id, User data) {
        return update(id, user -> {
            if (data.hasName()) {
                user.setName(data.getName());
            }
            if (data.hasEmail()) {
                user.setEmail(data.getEmail());
            }
            if (data.hasPassword()) {
                user.setPassword(data.getPassword());
            }
            if (data.hasAge()) {
                user.setAge(data.getAge());
            }
        });
    }

    @Override
    protected User toMessage(UserEntity user, Selection selection) {
        User.Builder message = User.newBuilder().setId(user.getId().toString());
        if (selection.includes("name") && user.getName() != null) {
            message.setName(user.getName());
        }
        if (selection.includes("email") && user.getEmail() != null) {
            message.setEmail(user.getEmail());
        }
        if (selection.includes("password") && user.getPassword() != null) {
            message.setPassword(user.getPassword());
        }
        if (selection.includes("age") && user.getAge() != null) {
            message.setAge(user.getAge());
        }
        if (selection.includes("createdAt")) {
            message.setCreatedAt(Timestamps.format(user.getCreatedAt()));
        }
        if (selection.includes("updatedAt")) {
            message.setUpdatedAt(Timestamps.format(user.getUpdatedAt()));
        }
        if (selection.includes("version")) {
            message.setVersion(user.getVersion());
        }
        return message.build();
    }

    @Override
    protected Message.Builder newMessageBuilder() {
        return User.newBuilder();
    }

    @Override
    protected String idOf(User user) {
        return user.getId();
    }
}
