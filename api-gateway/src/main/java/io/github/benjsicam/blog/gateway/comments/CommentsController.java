package io.github.benjsicam.blog.gateway.comments;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

import graphql.schema.DataFetchingEnvironment;
import io.github.benjsicam.blog.gateway.auth.RequestSession;
import io.github.benjsicam.blog.gateway.events.EventBus;
import io.github.benjsicam.blog.gateway.graphql.ApiException;
import io.github.benjsicam.blog.gateway.graphql.ErrorMessages;
import io.github.benjsicam.blog.gateway.graphql.InputLimits;
import io.github.benjsicam.blog.gateway.grpc.Callers;
import io.github.benjsicam.blog.gateway.grpc.GrpcCalls;
import io.github.benjsicam.blog.gateway.loaders.Loaders;
import io.github.benjsicam.blog.gateway.posts.PostModel;
import io.github.benjsicam.blog.gateway.query.Connection;
import io.github.benjsicam.blog.gateway.query.ConnectionArgs;
import io.github.benjsicam.blog.gateway.query.DeletePayload;
import io.github.benjsicam.blog.gateway.query.Queries;
import io.github.benjsicam.blog.gateway.users.UserModel;
import io.github.benjsicam.blog.proto.comment.Comment;
import io.github.benjsicam.blog.proto.comment.CommentsServiceGrpc.CommentsServiceBlockingStub;
import io.github.benjsicam.blog.proto.comment.CreateCommentInput;
import io.github.benjsicam.blog.proto.comment.PostVisibility;
import io.github.benjsicam.blog.proto.comment.UpdateCommentInput;
import io.github.benjsicam.blog.proto.commons.Id;
import io.github.benjsicam.blog.proto.commons.Query;
import io.github.benjsicam.blog.proto.post.PostsServiceGrpc.PostsServiceBlockingStub;
import io.github.benjsicam.blog.proto.user.User;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.Arguments;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.graphql.data.method.annotation.SubscriptionMapping;
import org.springframework.stereotype.Controller;
import reactor.core.publisher.Flux;

/**
 * The comments: the queries, the fields of a Comment, the changes of one's own comments, and the commentAdded
 * subscription. The comments of a draft are its author's alone, as the draft is (see {@link CommentVisibility}).
 */
@Controller
public class CommentsController {

    private static final Logger log = LoggerFactory.getLogger(CommentsController.class);

    public record CreateCommentData(String post, String text) {
    }

    public record UpdateCommentData(String text) {
    }

    private final CommentsServiceBlockingStub commentsService;

    private final PostsServiceBlockingStub postsService;

    private final EventBus eventBus;

    public CommentsController(CommentsServiceBlockingStub commentsService, PostsServiceBlockingStub postsService,
            EventBus eventBus) {
        this.commentsService = commentsService;
        this.postsService = postsService;
        this.eventBus = eventBus;
    }

    /** The comments on published posts, and on the signed-in user's own drafts: sign-in is optional. */
    @QueryMapping
    public Connection<CommentModel> comments(@Arguments ConnectionArgs args,
            @ContextValue(RequestSession.CONTEXT_KEY) RequestSession session) {
        String viewerId = session.optionalUser().map(User::getId).orElse(null);
        Query query = Queries.findMany(args, CommentVisibility.commentsVisibleTo(viewerId),
                Queries.search("text", args.q()), args.where());
        return CommentModel.connection(commentsService.findMany(query));
    }

    @QueryMapping
    public int commentCount(@Arguments ConnectionArgs args,
            @ContextValue(RequestSession.CONTEXT_KEY) RequestSession session) {
        String viewerId = session.optionalUser().map(User::getId).orElse(null);
        Query query = Queries.filter(CommentVisibility.commentsVisibleTo(viewerId),
                Queries.search("text", args.q()), args.where());
        return commentsService.count(query).getCount();
    }

    @SchemaMapping(typeName = "Comment")
    public CompletableFuture<UserModel> author(CommentModel comment, DataFetchingEnvironment environment) {
        if (comment.author() == null) {
            throw ApiException.notFound();
        }
        return Loaders.user(environment, comment.author());
    }

    /** The post, if the viewer may see it: NOT_FOUND for another user's draft, as the post query answers. */
    @SchemaMapping(typeName = "Comment")
    public CompletableFuture<PostModel> post(CommentModel comment,
            @ContextValue(RequestSession.CONTEXT_KEY) RequestSession session, DataFetchingEnvironment environment) {
        if (comment.post() == null) {
            throw ApiException.notFound();
        }
        String viewerId = session.knownViewerId().orElse(null);
        return Loaders.post(environment, comment.post()).thenApply(post -> {
            if (!post.isVisibleTo(viewerId)) {
                throw ApiException.notFound();
            }
            return post;
        });
    }

    @MutationMapping
    public CommentPayload createComment(@Argument CreateCommentData data,
            @ContextValue(RequestSession.CONTEXT_KEY) RequestSession session) {
        User user = session.requireUser();
        InputLimits.checkLength("text", data.text(), 1, InputLimits.COMMENT_MAX_LENGTH);

        // Only on a post the user can see: a draft is its author's alone
        Optional<PostModel> post = findPost(data.post());
        if (post.isEmpty() || !post.get().isVisibleTo(user.getId())) {
            throw ApiException.userInput(ErrorMessages.POST_NOT_FOUND);
        }

        CreateCommentInput.Builder input = CreateCommentInput.newBuilder()
                .setText(data.text())
                .setAuthor(user.getId())
                .setPost(data.post())
                .setPostDraft(!post.get().published());
        if (post.get().author() != null) {
            input.setPostAuthor(post.get().author());
        }
        CommentModel comment = CommentModel.of(commentsService.create(input.build()));

        // The post may have been unpublished, or published, meanwhile: its comments were hidden or shown before this
        // one existed
        comment = recheckVisibility(comment);

        // The comment is saved by then: a failure to announce it is logged, so that a retry does not post it twice
        try {
            eventBus.publish(EventBus.COMMENT_ADDED, comment);
        } catch (RuntimeException e) {
            log.atError().addKeyValue("commentId", comment.id()).setCause(e).log("Failed to announce a new comment");
        }
        return new CommentPayload(comment);
    }

    @MutationMapping
    public CommentPayload updateComment(@Argument String id, @Argument UpdateCommentData data,
            @ContextValue(RequestSession.CONTEXT_KEY) RequestSession session) {
        User user = session.requireUser();
        InputLimits.checkLength("text", data.text(), 1, InputLimits.COMMENT_MAX_LENGTH);

        Comment.Builder changes = Comment.newBuilder();
        if (data.text() != null) {
            changes.setText(data.text());
        }
        Comment updated = Callers.asUser(commentsService, user.getId())
                .update(UpdateCommentInput.newBuilder().setId(id).setData(changes).build());
        return new CommentPayload(CommentModel.of(updated));
    }

    @MutationMapping
    public DeletePayload deleteComment(@Argument String id,
            @ContextValue(RequestSession.CONTEXT_KEY) RequestSession session) {
        User user = session.requireUser();
        int deleted = commentsService.deleteMany(Queries.filter(Map.of("id", id, "author", user.getId()))).getCount();
        return new DeletePayload(deleted);
    }

    /** The new comments of a post. Open to everyone: a comment on a draft is its author's alone. */
    @SubscriptionMapping
    public Flux<CommentModel> commentAdded(@Argument String post) {
        return eventBus.subscribe(EventBus.COMMENT_ADDED, CommentModel.class,
                comment -> post.equals(comment.post()) && !comment.postDraft());
    }

    /**
     * Brings a new comment in line with its post, which may have changed between createComment's look at it and the
     * comment's creation: a post unpublished meanwhile hid its comments before this one existed, and a draft published
     * meanwhile showed them. A comment whose post can no longer be read (deleted, or the posts service failing) is
     * taken back, and so is one that cannot be hidden on a draft, and the request fails, for the client to retry.
     */
    private CommentModel recheckVisibility(CommentModel comment) {
        Optional<PostModel> post;
        try {
            post = findPost(comment.post());
        } catch (RuntimeException e) {
            takeBack(comment);
            throw e;
        }
        if (post.isEmpty()) {
            takeBack(comment);
            throw ApiException.userInput(ErrorMessages.POST_NOT_FOUND);
        }

        boolean draft = !post.get().published();
        if (comment.postDraft() == draft) {
            return comment;
        }
        try {
            commentsService.setPostVisibility(PostVisibility.newBuilder()
                    .setPost(post.get().id())
                    .setDraft(draft)
                    .setAuthor(post.get().author() == null ? "" : post.get().author())
                    .build());
            return comment.withPostDraft(draft);
        } catch (RuntimeException e) {
            // Left hidden on a post published meanwhile, the comment is its post author's alone until the post changes
            // again: logged. Left visible on a draft, it would show the draft to others.
            if (!draft) {
                log.atError().addKeyValue("commentId", comment.id()).setCause(e)
                        .log("Failed to show a new comment on a post published meanwhile");
                return comment;
            }
            takeBack(comment);
            throw e;
        }
    }

    /** Deletes a new comment that must not stay (logged if that fails too). */
    private void takeBack(CommentModel comment) {
        try {
            commentsService.deleteMany(Queries.filter(Map.of("id", comment.id())));
        } catch (RuntimeException e) {
            log.atError().addKeyValue("commentId", comment.id()).setCause(e).log("Failed to take back a new comment");
        }
    }

    private Optional<PostModel> findPost(String id) {
        return GrpcCalls.ifFound(() -> postsService.findUnique(Id.newBuilder().setId(id).build())).map(PostModel::of);
    }
}
