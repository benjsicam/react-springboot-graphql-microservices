package io.github.benjsicam.blog.gateway.users;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

import graphql.schema.DataFetchingEnvironment;
import io.github.benjsicam.blog.gateway.auth.AuthCookies;
import io.github.benjsicam.blog.gateway.auth.PasswordResets;
import io.github.benjsicam.blog.gateway.auth.Passwords;
import io.github.benjsicam.blog.gateway.auth.RateLimit;
import io.github.benjsicam.blog.gateway.auth.RateLimiter;
import io.github.benjsicam.blog.gateway.auth.RequestSession;
import io.github.benjsicam.blog.gateway.auth.Sessions;
import io.github.benjsicam.blog.gateway.comments.CommentModel;
import io.github.benjsicam.blog.gateway.comments.CommentVisibility;
import io.github.benjsicam.blog.gateway.graphql.ApiException;
import io.github.benjsicam.blog.gateway.graphql.ErrorMessages;
import io.github.benjsicam.blog.gateway.graphql.InputLimits;
import io.github.benjsicam.blog.gateway.grpc.GrpcCalls;
import io.github.benjsicam.blog.gateway.loaders.Loaders;
import io.github.benjsicam.blog.gateway.mailer.Mailer;
import io.github.benjsicam.blog.gateway.posts.PostModel;
import io.github.benjsicam.blog.gateway.query.Connection;
import io.github.benjsicam.blog.gateway.query.ConnectionArgs;
import io.github.benjsicam.blog.gateway.query.DeletePayload;
import io.github.benjsicam.blog.gateway.query.Queries;
import io.github.benjsicam.blog.proto.comment.CommentsServiceGrpc.CommentsServiceBlockingStub;
import io.github.benjsicam.blog.proto.commons.Id;
import io.github.benjsicam.blog.proto.commons.Query;
import io.github.benjsicam.blog.proto.post.PostsServiceGrpc.PostsServiceBlockingStub;
import io.github.benjsicam.blog.proto.user.UpdateUserInput;
import io.github.benjsicam.blog.proto.user.User;
import io.github.benjsicam.blog.proto.user.UsersServiceGrpc.UsersServiceBlockingStub;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.Arguments;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.stereotype.Controller;

/** The users: the queries, the fields of a User, and the changes of one's own account. */
@Controller
public class UsersController {

    private static final Logger log = LoggerFactory.getLogger(UsersController.class);

    public record UpdateProfileInput(String name, Integer age) {
    }

    public record UpdateEmailInput(String email, String currentPassword) {
    }

    public record UpdatePasswordInput(String currentPassword, String newPassword, String confirmPassword) {
    }

    private final UsersServiceBlockingStub usersService;

    private final PostsServiceBlockingStub postsService;

    private final CommentsServiceBlockingStub commentsService;

    private final Passwords passwords;

    private final Sessions sessions;

    private final AuthCookies authCookies;

    private final RateLimiter rateLimiter;

    private final PasswordResets passwordResets;

    private final Mailer mailer;

    public UsersController(UsersServiceBlockingStub usersService, PostsServiceBlockingStub postsService,
            CommentsServiceBlockingStub commentsService, Passwords passwords, Sessions sessions,
            AuthCookies authCookies, RateLimiter rateLimiter, PasswordResets passwordResets, Mailer mailer) {
        this.usersService = usersService;
        this.postsService = postsService;
        this.commentsService = commentsService;
        this.passwords = passwords;
        this.sessions = sessions;
        this.authCookies = authCookies;
        this.rateLimiter = rateLimiter;
        this.passwordResets = passwordResets;
        this.mailer = mailer;
    }

    @QueryMapping
    public Connection<UserModel> users(@Arguments ConnectionArgs args,
            @ContextValue(RequestSession.CONTEXT_KEY) RequestSession session) {
        session.requireUser();
        Query query = Queries.findMany(args, Queries.search("name", args.q()), args.where());
        return UserModel.connection(usersService.findMany(query));
    }

    @QueryMapping
    public UserModel user(@Argument String id, @ContextValue(RequestSession.CONTEXT_KEY) RequestSession session) {
        session.requireUser();
        return UserModel.of(usersService.findUnique(Id.newBuilder().setId(id).build()));
    }

    @QueryMapping
    public int userCount(@Arguments ConnectionArgs args,
            @ContextValue(RequestSession.CONTEXT_KEY) RequestSession session) {
        session.requireUser();
        return usersService.count(Queries.filter(Queries.search("name", args.q()), args.where())).getCount();
    }

    @QueryMapping
    public UserModel me(@ContextValue(RequestSession.CONTEXT_KEY) RequestSession session) {
        return UserModel.of(session.requireUser());
    }

    /** Only to the user themselves: null for anyone else, so that the API does not hand out every member's email. */
    @SchemaMapping(typeName = "User")
    public String email(UserModel user, @ContextValue(RequestSession.CONTEXT_KEY) RequestSession session) {
        boolean self = session.knownViewerId().map(user.id()::equals).orElse(false);
        return self ? user.email() : null;
    }

    /** Published posts, and drafts only to their author. */
    @SchemaMapping(typeName = "User")
    public CompletableFuture<Connection<PostModel>> posts(UserModel user, @Arguments ConnectionArgs args,
            @ContextValue(RequestSession.CONTEXT_KEY) RequestSession session, DataFetchingEnvironment environment) {
        String viewerId = session.knownViewerId().orElse(null);
        Query query = Queries.findMany(args,
                PostModel.visibleTo(viewerId), Queries.search("title", args.q()), args.where());
        return Loaders.postsByAuthor(environment, user.id(), query);
    }

    /** The comments on published posts, and on the viewer's own drafts. */
    @SchemaMapping(typeName = "User")
    public CompletableFuture<Connection<CommentModel>> comments(UserModel user, @Arguments ConnectionArgs args,
            @ContextValue(RequestSession.CONTEXT_KEY) RequestSession session, DataFetchingEnvironment environment) {
        String viewerId = session.knownViewerId().orElse(null);
        Query query = Queries.findMany(args,
                CommentVisibility.commentsVisibleTo(viewerId), Queries.search("text", args.q()), args.where());
        return Loaders.commentsByAuthor(environment, user.id(), query);
    }

    @MutationMapping
    public UserPayload updateProfile(@Argument UpdateProfileInput data,
            @ContextValue(RequestSession.CONTEXT_KEY) RequestSession session) {
        User user = session.requireUser();
        InputLimits.checkLength("name", data.name(), 1, InputLimits.NAME_MAX_LENGTH);
        InputLimits.checkAge(data.age());

        // The fields whose value differs from the account's, before the update
        List<String> changes = new ArrayList<>();
        User.Builder changed = User.newBuilder();
        if (data.name() != null) {
            changed.setName(data.name());
            if (!data.name().equals(user.getName())) {
                changes.add("name");
            }
        }
        if (data.age() != null) {
            changed.setAge(data.age());
            if (!user.hasAge() || !Objects.equals(user.getAge(), data.age())) {
                changes.add("age");
            }
        }

        User updated = usersService.update(UpdateUserInput.newBuilder().setId(user.getId()).setData(changed).build());

        if (!changes.isEmpty()) {
            mailer.send(Mailer.Template.PROFILE_UPDATED, updated.getEmail(),
                    Map.of("name", updated.getName(), "changes", changes));
        }
        return new UserPayload(UserModel.of(updated));
    }

    @MutationMapping
    public UserPayload updateEmail(@Argument UpdateEmailInput data,
            @ContextValue(RequestSession.CONTEXT_KEY) RequestSession session) {
        User user = session.requireUser();
        if (data == null) {
            throw ApiException.userInput(ErrorMessages.UPDATE_EMAIL_FAILED);
        }
        InputLimits.checkLength("email", data.email(), InputLimits.EMAIL_MAX_LENGTH);

        rateLimiter.consume(RateLimit.PASSWORD_CHECK_PER_ACCOUNT.hit(user.getId()));

        // The password first, so that only the account's owner learns whether an email is taken
        if (!isCurrentPassword(user, data.currentPassword())) {
            throw ApiException.userInput(ErrorMessages.UPDATE_EMAIL_FAILED);
        }
        if (usersService.count(Queries.filter(Map.of("email", data.email()))).getCount() >= 1) {
            throw ApiException.userInput(ErrorMessages.EMAIL_TAKEN);
        }

        String previousEmail = user.getEmail();
        User updated = GrpcCalls.unlessAlreadyExists(
                () -> usersService.update(UpdateUserInput.newBuilder()
                        .setId(user.getId())
                        .setData(User.newBuilder().setEmail(data.email()))
                        .build()),
                ApiException.userInput(ErrorMessages.EMAIL_TAKEN));

        rateLimiter.reset(RateLimit.PASSWORD_CHECK_PER_ACCOUNT.hit(user.getId()));
        revokeOtherSessions(session, updated);

        // Both addresses: the previous one so that its owner learns of a change they did not make
        mailer.send(Mailer.Template.EMAIL_CHANGED, updated.getEmail(), Map.of("name", updated.getName()));
        mailer.send(Mailer.Template.EMAIL_CHANGED_PREVIOUS, previousEmail, Map.of("name", updated.getName()));
        return new UserPayload(UserModel.of(updated));
    }

    @MutationMapping
    public UserPayload updatePassword(@Argument UpdatePasswordInput data,
            @ContextValue(RequestSession.CONTEXT_KEY) RequestSession session) {
        User user = session.requireUser();
        if (data == null) {
            throw ApiException.userInput(ErrorMessages.UPDATE_PASSWORD_FAILED);
        }

        rateLimiter.consume(RateLimit.PASSWORD_CHECK_PER_ACCOUNT.hit(user.getId()));

        boolean isSame = isCurrentPassword(user, data.currentPassword());
        boolean isConfirmed = Objects.equals(data.newPassword(), data.confirmPassword());
        if (!isSame || !isConfirmed) {
            throw ApiException.userInput(ErrorMessages.UPDATE_PASSWORD_FAILED);
        }

        String password = passwords.hash(data.newPassword());
        User updated = usersService.update(UpdateUserInput.newBuilder()
                .setId(user.getId())
                .setData(User.newBuilder().setPassword(password))
                .build());

        rateLimiter.reset(RateLimit.PASSWORD_CHECK_PER_ACCOUNT.hit(user.getId()));
        revokeOtherSessions(session, updated);

        mailer.send(Mailer.Template.PASSWORD_CHANGED, updated.getEmail(), Map.of("name", updated.getName()));
        return new UserPayload(UserModel.of(updated));
    }

    /**
     * Deletes the account with everything it wrote: the comments on its posts, its comments and its posts, before the
     * account itself. Each step can run again, so that a failure part way leaves the account in place for a retry.
     * Every session then ends, on every device.
     */
    @MutationMapping
    public DeletePayload deleteAccount(@ContextValue(RequestSession.CONTEXT_KEY) RequestSession session) {
        User user = session.requireUser();

        commentsService.deleteMany(Queries.filter(Map.of("postAuthor", user.getId())));
        commentsService.deleteMany(Queries.filter(Map.of("author", user.getId())));
        postsService.deleteMany(Queries.filter(Map.of("author", user.getId())));
        int deleted = usersService.deleteMany(Queries.filter(Map.of("id", user.getId()))).getCount();

        // The account is gone by then: the cookies are cleared, and its sessions revoked, whatever happens
        authCookies.clear(session.responseCookies());
        try {
            sessions.revokeAll(user.getId());
        } catch (RuntimeException e) {
            log.error("Failed to revoke the sessions of a deleted account", e);
        }
        return new DeletePayload(deleted);
    }

    /**
     * Whether this is the account's password. The signed-in user comes from the users service's cache, which never
     * holds the password hash: it is read from the database, only here.
     */
    private boolean isCurrentPassword(User user, String password) {
        Query query = Query.newBuilder()
                .setWhere(Queries.json(Map.of("id", user.getId())))
                .addSelect("password")
                .build();
        return passwords.matches(password, usersService.findFirst(query).getPassword());
    }

    /**
     * After a change of credentials (email or password): every session, on every device, every access token and any
     * password reset link, ends; the one that made the change continues with new tokens.
     */
    private void revokeOtherSessions(RequestSession session, User user) {
        authCookies.set(session.responseCookies(), sessions.revokeAllButNew(user));
        // A reset link mailed before (possibly to the previous address) no longer works either
        passwordResets.revoke(user.getId());
    }
}
