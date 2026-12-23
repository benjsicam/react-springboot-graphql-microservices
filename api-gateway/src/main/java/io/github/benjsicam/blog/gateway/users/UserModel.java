package io.github.benjsicam.blog.gateway.users;

import java.util.List;

import io.github.benjsicam.blog.gateway.query.Connection;
import io.github.benjsicam.blog.gateway.query.Edge;
import io.github.benjsicam.blog.gateway.query.PageInfoModel;
import io.github.benjsicam.blog.proto.user.FindUsersPayload;
import io.github.benjsicam.blog.proto.user.User;

/**
 * A user as the schema's User type shows it. The email is shown only to the user themselves (see UsersController); the
 * password hash is never part of it.
 */
public record UserModel(
        String id,
        String name,
        String email,
        Integer age,
        String createdAt,
        String updatedAt,
        int version) {

    public static UserModel of(User user) {
        return new UserModel(
                user.getId(),
                user.getName(),
                user.hasEmail() ? user.getEmail() : null,
                user.hasAge() ? user.getAge() : null,
                user.getCreatedAt(),
                user.getUpdatedAt(),
                user.getVersion());
    }

    /** A page of users, as users-svc answers it. */
    public static Connection<UserModel> connection(FindUsersPayload payload) {
        List<Edge<UserModel>> edges = payload.getEdgesList().stream()
                .map(edge -> new Edge<>(of(edge.getNode()), edge.getCursor()))
                .toList();
        return new Connection<>(edges, PageInfoModel.of(payload.getPageInfo()));
    }
}
