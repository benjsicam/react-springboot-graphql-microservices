package io.github.benjsicam.blog.gateway.posts;

import java.util.Map;
import java.util.concurrent.CompletableFuture;

import graphql.schema.DataFetchingEnvironment;
import io.github.benjsicam.blog.gateway.auth.RequestSession;
import io.github.benjsicam.blog.gateway.comments.CommentModel;
import io.github.benjsicam.blog.gateway.events.EventBus;
import io.github.benjsicam.blog.gateway.graphql.ApiException;
import io.github.benjsicam.blog.gateway.graphql.InputLimits;
import io.github.benjsicam.blog.gateway.grpc.Callers;
import io.github.benjsicam.blog.gateway.loaders.Loaders;
import io.github.benjsicam.blog.gateway.query.Connection;
import io.github.benjsicam.blog.gateway.query.ConnectionArgs;
import io.github.benjsicam.blog.gateway.query.DeletePayload;
import io.github.benjsicam.blog.gateway.query.Queries;
import io.github.benjsicam.blog.gateway.users.UserModel;
import io.github.benjsicam.blog.proto.comment.CommentsServiceGrpc.CommentsServiceBlockingStub;
import io.github.benjsicam.blog.proto.comment.PostVisibility;
import io.github.benjsicam.blog.proto.commons.Id;
import io.github.benjsicam.blog.proto.commons.Query;
import io.github.benjsicam.blog.proto.post.CreatePostInput;
import io.github.benjsicam.blog.proto.post.Post;
import io.github.benjsicam.blog.proto.post.PostsServiceGrpc.PostsServiceBlockingStub;
import io.github.benjsicam.blog.proto.post.UpdatePostInput;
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
 * The posts: the queries, the fields of a Post, the changes of one's own posts, and the postAdded subscription. A draft
 * is its author's alone: anyone else is answered as if it did not exist, and so are its comments.
 */
@Controller
public class PostsController {

    private static final Logger log = LoggerFactory.getLogger(PostsController.class);

    public record CreatePostData(String title, String body, boolean published) {
    }

    public record UpdatePostData(String title, String body, Boolean published) {
    }

    private final PostsServiceBlockingStub postsService;

    private final CommentsServiceBlockingStub commentsService;

    private final EventBus eventBus;

    public PostsController(PostsServiceBlockingStub postsService, CommentsServiceBlockingStub commentsService,
            EventBus eventBus) {
        this.postsService = postsService;
        this.commentsService = commentsService;
        this.eventBus = eventBus;
    }

    /** Published posts, and the signed-in user's own drafts: sign-in is optional. */
    @QueryMapping
    public Connection<PostModel> posts(@Arguments ConnectionArgs args,
            @ContextValue(RequestSession.CONTEXT_KEY) RequestSession session) {
        String viewerId = session.optionalUser().map(User::getId).orElse(null);
        Query query = Queries.findMany(args,
                PostModel.visibleTo(viewerId), Queries.search("title", args.q()), args.where());
        return PostModel.connection(postsService.findMany(query));
    }

    /** A published post, or a draft of the signed-in user: anyone else's draft is NOT_FOUND, as if it did not exist. */
    @QueryMapping
    public PostModel post(@Argument String id, @ContextValue(RequestSession.CONTEXT_KEY) RequestSession session) {
        String viewerId = session.optionalUser().map(User::getId).orElse(null);
        PostModel post = PostModel.of(postsService.findUnique(Id.newBuilder().setId(id).build()));
        if (!post.isVisibleTo(viewerId)) {
            throw ApiException.notFound();
        }
        return post;
    }

    @QueryMapping
    public int postCount(@Arguments ConnectionArgs args,
            @ContextValue(RequestSession.CONTEXT_KEY) RequestSession session) {
        String viewerId = session.optionalUser().map(User::getId).orElse(null);
        Query query = Queries.filter(PostModel.visibleTo(viewerId), Queries.search("title", args.q()), args.where());
        return postsService.count(query).getCount();
    }

    @QueryMapping
    public Connection<PostModel> myPosts(@Arguments ConnectionArgs args,
            @ContextValue(RequestSession.CONTEXT_KEY) RequestSession session) {
        User user = session.requireUser();
        Query query = Queries.findMany(args,
                Map.of("author", user.getId()), Queries.search("title", args.q()), args.where());
        return PostModel.connection(postsService.findMany(query));
    }

    @SchemaMapping(typeName = "Post")
    public CompletableFuture<UserModel> author(PostModel post, DataFetchingEnvironment environment) {
        if (post.author() == null) {
            throw ApiException.notFound();
        }
        return Loaders.user(environment, post.author());
    }

    @SchemaMapping(typeName = "Post")
    public CompletableFuture<Connection<CommentModel>> comments(PostModel post, @Arguments ConnectionArgs args,
            DataFetchingEnvironment environment) {
        Query query = Queries.findMany(args, Queries.search("text", args.q()), args.where());
        return Loaders.commentsByPost(environment, post.id(), query);
    }

    @MutationMapping
    public PostPayload createPost(@Argument CreatePostData data,
            @ContextValue(RequestSession.CONTEXT_KEY) RequestSession session) {
        User user = session.requireUser();
        checkPost(data.title(), data.body());

        Post created = postsService.create(CreatePostInput.newBuilder()
                .setTitle(data.title())
                .setBody(data.body())
                .setPublished(data.published())
                .setAuthor(user.getId())
                .build());
        PostModel post = PostModel.of(created);

        // postAdded is open to everyone, so a draft must never reach it
        if (post.published()) {
            eventBus.publish(EventBus.POST_ADDED, post);
        }
        return new PostPayload(post);
    }

    /**
     * Changes a post of the signed-in user. Its comments follow it: they are hidden while it is a draft, before it
     * becomes one, and shown again once it is published, so that a draft's comments never show to anyone else.
     */
    @MutationMapping
    public PostPayload updatePost(@Argument String id, @Argument UpdatePostData data,
            @ContextValue(RequestSession.CONTEXT_KEY) RequestSession session) {
        User user = session.requireUser();
        checkPost(data.title(), data.body());

        // A draft that this update publishes is announced then, as createPost announces a post created published
        boolean wasDraft = Boolean.TRUE.equals(data.published()) && isDraft(id);

        // The comments of a post that becomes a draft are hidden before it changes, and only when the caller is its
        // author: if that fails, the post stays published, with its comments (shown again if some were hidden)
        boolean unpublishing = false;
        boolean wasPublished = false;
        if (Boolean.FALSE.equals(data.published())) {
            Post current = postsService.findUnique(Id.newBuilder().setId(id).build());
            if (user.getId().equals(current.getAuthor())) {
                unpublishing = true;
                wasPublished = current.getPublished();
                try {
                    setPostVisibility(id, true, user.getId());
                } catch (RuntimeException e) {
                    if (wasPublished) {
                        showCommentsAgain(id, user.getId());
                    }
                    throw e;
                }
            }
        }

        Post.Builder changes = Post.newBuilder();
        if (data.title() != null) {
            changes.setTitle(data.title());
        }
        if (data.body() != null) {
            changes.setBody(data.body());
        }
        if (data.published() != null) {
            changes.setPublished(data.published());
        }

        PostModel post;
        try {
            post = PostModel.of(Callers.asUser(postsService, user.getId())
                    .update(UpdatePostInput.newBuilder().setId(id).setData(changes).build()));
        } catch (RuntimeException e) {
            // The post did not change: its comments, hidden for it, are shown again
            if (wasPublished) {
                showCommentsAgain(id, user.getId());
            }
            throw e;
        }

        // Hidden again once the post is a draft: a comment created meanwhile, by someone who found the post published,
        // is hidden too (createComment checks the post once more after it creates one). A failure is answered as one,
        // so that the client retries: the update can run again
        if (unpublishing && !post.published()) {
            setPostVisibility(id, true, user.getId());
        }

        // Announced first: a retry after a failure below finds the post published already, and would not announce
        // it. The post is saved by then, so a failure to announce it is logged
        if (wasDraft && post.published()) {
            try {
                eventBus.publish(EventBus.POST_ADDED, post);
            } catch (RuntimeException e) {
                log.atError().addKeyValue("postId", id).setCause(e).log("Failed to announce a published post");
            }
        }

        // Shown again once it is published. A failure is answered as one, so that the client retries
        if (post.published() && Boolean.TRUE.equals(data.published())) {
            setPostVisibility(id, false, post.author());
        }
        return new PostPayload(post);
    }

    @MutationMapping
    public DeletePayload deletePost(@Argument String id,
            @ContextValue(RequestSession.CONTEXT_KEY) RequestSession session) {
        User user = session.requireUser();
        int deleted = postsService.deleteMany(Queries.filter(Map.of("id", id, "author", user.getId()))).getCount();

        // Its comments go with it. The post is gone by then: a failure here is logged, not answered as one that the
        // client would retry, finding no post
        if (deleted > 0) {
            try {
                commentsService.deleteMany(Queries.filter(Map.of("post", id)));
            } catch (RuntimeException e) {
                log.atError().addKeyValue("postId", id).setCause(e)
                        .log("Failed to delete the comments of a deleted post");
            }
        }
        return new DeletePayload(deleted);
    }

    @SubscriptionMapping
    public Flux<PostModel> postAdded() {
        return eventBus.subscribe(EventBus.POST_ADDED, PostModel.class, post -> true);
    }

    /** Refuses a title or body outside the limits that every implementation of this API shares. */
    private static void checkPost(String title, String body) {
        InputLimits.checkLength("title", title, 1, InputLimits.TITLE_MAX_LENGTH);
        InputLimits.checkLength("body", body, InputLimits.BODY_MAX_LENGTH);
    }

    private boolean isDraft(String id) {
        return postsService.count(Queries.filter(Map.of("id", id, "published", false))).getCount() > 0;
    }

    private void setPostVisibility(String post, boolean draft, String author) {
        commentsService.setPostVisibility(PostVisibility.newBuilder()
                .setPost(post)
                .setDraft(draft)
                .setAuthor(author == null ? "" : author)
                .build());
    }

    /** Shows again the comments of a post that stays published (logged if that fails). */
    private void showCommentsAgain(String post, String author) {
        try {
            setPostVisibility(post, false, author);
        } catch (RuntimeException e) {
            log.atError().addKeyValue("postId", post).setCause(e)
                    .log("Failed to show again the comments of a post that stayed published");
        }
    }
}
