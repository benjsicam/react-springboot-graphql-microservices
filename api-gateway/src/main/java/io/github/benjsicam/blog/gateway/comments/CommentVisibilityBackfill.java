package io.github.benjsicam.blog.gateway.comments;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import io.github.benjsicam.blog.gateway.grpc.GrpcCalls;
import io.github.benjsicam.blog.gateway.query.Queries;
import io.github.benjsicam.blog.proto.comment.CommentEdge;
import io.github.benjsicam.blog.proto.comment.CommentsServiceGrpc.CommentsServiceBlockingStub;
import io.github.benjsicam.blog.proto.comment.PostVisibility;
import io.github.benjsicam.blog.proto.commons.Id;
import io.github.benjsicam.blog.proto.commons.Query;
import io.github.benjsicam.blog.proto.post.Post;
import io.github.benjsicam.blog.proto.post.PostsServiceGrpc.PostsServiceBlockingStub;
import io.grpc.Status;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

/**
 * Brings the comments written before comments carried their post's visibility in line with their posts. Until then
 * each counts as on a published post, so that the comments of a draft would show to everyone, and deleting the post's
 * author would leave them behind. comments-svc's migration cannot do it, as posts and comments live in separate
 * databases. Such a comment has no postAuthor: every comment since gets its post's. It runs in the background each
 * time the gateway starts, and after the first time finds nothing to do in one query; every replica may run it at
 * once, as each step can run again. Turn it off with {@code blog.gateway.comment-visibility-backfill=false}.
 */
@Component
@ConditionalOnBooleanProperty(name = "blog.gateway.comment-visibility-backfill", matchIfMissing = true)
public class CommentVisibilityBackfill implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(CommentVisibilityBackfill.class);

    /** How many comments are looked at in each round. */
    static final int PAGE_SIZE = 100;

    /** How long to wait before trying again when a service does not answer, as while the stack starts. */
    static final Duration RETRY_DELAY = Duration.ofSeconds(30);

    /** The answers of a service that is down or does not answer in time: every other post would fail the same way. */
    private static final Set<Status.Code> OUTAGE = Set.of(Status.Code.UNAVAILABLE, Status.Code.DEADLINE_EXCEEDED);

    private final CommentsServiceBlockingStub commentsService;

    private final PostsServiceBlockingStub postsService;

    /** The posts brought in line by every attempt: those of an attempt that failed are done, and not looked at again. */
    private final Set<String> done = ConcurrentHashMap.newKeySet();

    /**
     * The posts whose comments it wrote, or tried to, without reading the post back after: the write may be undoing a
     * publish or unpublish, and their comments no longer lack their post author, so that the next attempt would not
     * find them by that.
     */
    private final Set<String> unsure = ConcurrentHashMap.newKeySet();

    private volatile boolean running;

    private Thread worker;

    public CommentVisibilityBackfill(CommentsServiceBlockingStub commentsService,
            PostsServiceBlockingStub postsService) {
        this.commentsService = commentsService;
        this.postsService = postsService;
    }

    /** Starts in the background: the gateway answers meanwhile. */
    @Override
    public void start() {
        running = true;
        worker = Thread.ofVirtual().name("comment-visibility-backfill").start(this::attemptUntilDone);
    }

    @Override
    public void stop() {
        running = false;
        if (worker != null) {
            worker.interrupt();
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    /** Runs, and again later if a service fails, until it is done or the gateway stops. */
    void attemptUntilDone() {
        while (running) {
            try {
                run();
                if (!done.isEmpty() && running) {
                    log.atInfo().addKeyValue("posts", done.size()).log("Brought older comments in line with their posts");
                }
                return;
            } catch (RuntimeException e) {
                if (!running) {
                    return;
                }
                log.warn("Failed to bring older comments in line with their posts; trying again later", e);
            }
            try {
                Thread.sleep(RETRY_DELAY);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    /**
     * One attempt, until the gateway stops: the posts it left unsure, then every comment without its post author; how
     * many posts every attempt took. A post that fails is left for the next attempt, so that one whose comments cannot
     * be written does not hold up the others; while a service is down, it stops at once.
     *
     * <p>It goes through those comments by id, each page after the last id of the one before: a cursor would not do,
     * as the comments of a page leave the filter once they are brought in line.
     */
    int run() {
        int failed = 0;

        for (String post : new ArrayList<>(unsure)) {
            if (!running) {
                return done.size();
            }
            failed += bring(post) ? 0 : 1;
        }

        String last = null;
        while (running) {
            Map<String, Object> where = new HashMap<>();
            where.put("postAuthor", null);
            if (last != null) {
                where.put("id", Map.of("gt", last));
            }
            List<CommentEdge> edges = commentsService.findMany(Query.newBuilder()
                    .setWhere(Queries.json(where))
                    .setOrderBy(Queries.json(List.of(Map.of("id", "asc"))))
                    .addSelect("id")
                    .addSelect("post")
                    .setTake(PAGE_SIZE)
                    .build()).getEdgesList();

            // A comment on no post (the column allows it, though the gateway never writes one) has no post to follow
            Set<String> posts = new LinkedHashSet<>();
            for (CommentEdge edge : edges) {
                if (edge.getNode().hasPost() && !edge.getNode().getPost().isEmpty()) {
                    posts.add(edge.getNode().getPost());
                }
            }
            for (String post : posts) {
                if (!running) {
                    break;
                }
                failed += bring(post) ? 0 : 1;
            }

            if (edges.size() < PAGE_SIZE) {
                break;
            }
            last = edges.get(edges.size() - 1).getNode().getId();
        }

        if (failed > 0) {
            throw new IllegalStateException("Posts left to bring their comments in line with: " + failed);
        }
        return done.size();
    }

    /** Whether the comments of a post are in line with it now; an outage ends the attempt. */
    private boolean bring(String post) {
        try {
            bringInLine(post);
            done.add(post);
            return true;
        } catch (RuntimeException e) {
            boolean outage = OUTAGE.stream().anyMatch(code -> GrpcCalls.hasCode(e, code));
            if (!running || outage) {
                throw e;
            }
            log.atWarn().addKeyValue("post", post).setCause(e)
                    .log("Failed to bring the comments of a post in line with it; trying again later");
            return false;
        }
    }

    /**
     * Records on every comment of a post whether it is a draft and who wrote it, or deletes them if the post is gone.
     * It reads the post again after each write, and writes again until what it wrote is what the post still is: a
     * publish or unpublish between its read and its write would otherwise be undone by the write, the comments of a
     * draft shown to everyone. Until that read, the post is unsure.
     */
    private void bringInLine(String id) {
        PostVisibility written = null;
        while (true) {
            Optional<Post> post = GrpcCalls.ifFound(() -> postsService.findUnique(Id.newBuilder().setId(id).build()));
            if (post.isEmpty()) {
                // Left by a post deleted before deleting a post took its comments with it
                commentsService.deleteMany(Queries.filter(Map.of("post", id)));
                unsure.remove(id);
                return;
            }

            PostVisibility visibility = PostVisibility.newBuilder()
                    .setPost(id)
                    .setDraft(!post.get().getPublished())
                    .setAuthor(post.get().hasAuthor() ? post.get().getAuthor() : "")
                    .build();

            if (visibility.getAuthor().isEmpty()) {
                // A post without an author leaves no one to record, and the comments service refuses an empty author:
                // its comments stay as they are, shown to everyone
                if (visibility.getDraft()) {
                    log.atWarn().addKeyValue("post", id)
                            .log("A draft without an author: its older comments are left as they are");
                }
                unsure.remove(id);
                return;
            }

            if (visibility.equals(written)) {
                unsure.remove(id);
                return;
            }

            unsure.add(id);
            commentsService.setPostVisibility(visibility);
            written = visibility;
        }
    }
}
