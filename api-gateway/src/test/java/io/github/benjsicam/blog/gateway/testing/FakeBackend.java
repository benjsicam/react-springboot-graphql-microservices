package io.github.benjsicam.blog.gateway.testing;

import java.io.IOException;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;

import io.github.benjsicam.blog.proto.comment.Comment;
import io.github.benjsicam.blog.proto.comment.CommentEdge;
import io.github.benjsicam.blog.proto.comment.CommentsServiceGrpc;
import io.github.benjsicam.blog.proto.comment.CreateCommentInput;
import io.github.benjsicam.blog.proto.comment.FindCommentsBatchPayload;
import io.github.benjsicam.blog.proto.comment.FindCommentsPayload;
import io.github.benjsicam.blog.proto.comment.PostVisibility;
import io.github.benjsicam.blog.proto.comment.UpdateCommentInput;
import io.github.benjsicam.blog.proto.commons.BatchQuery;
import io.github.benjsicam.blog.proto.commons.Count;
import io.github.benjsicam.blog.proto.commons.Id;
import io.github.benjsicam.blog.proto.commons.Query;
import io.github.benjsicam.blog.proto.mailer.MailerServiceGrpc;
import io.github.benjsicam.blog.proto.mailer.SendMailInput;
import io.github.benjsicam.blog.proto.mailer.SendMailPayload;
import io.github.benjsicam.blog.proto.post.CreatePostInput;
import io.github.benjsicam.blog.proto.post.FindPostsBatchPayload;
import io.github.benjsicam.blog.proto.post.FindPostsPayload;
import io.github.benjsicam.blog.proto.post.Post;
import io.github.benjsicam.blog.proto.post.PostEdge;
import io.github.benjsicam.blog.proto.post.PostsServiceGrpc;
import io.github.benjsicam.blog.proto.post.UpdatePostInput;
import io.github.benjsicam.blog.proto.search.SearchInput;
import io.github.benjsicam.blog.proto.search.SearchPayload;
import io.github.benjsicam.blog.proto.search.SearchServiceGrpc;
import io.github.benjsicam.blog.proto.user.CreateUserInput;
import io.github.benjsicam.blog.proto.user.FindUsersPayload;
import io.github.benjsicam.blog.proto.user.UpdateUserInput;
import io.github.benjsicam.blog.proto.user.User;
import io.github.benjsicam.blog.proto.user.UserEdge;
import io.github.benjsicam.blog.proto.user.UsersServiceGrpc;
import io.grpc.Context;
import io.grpc.Contexts;
import io.grpc.Metadata;
import io.grpc.Server;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.ServerInterceptors;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.health.v1.HealthCheckResponse;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.protobuf.services.HealthStatusManager;
import io.grpc.stub.StreamObserver;

/**
 * The microservices, faked in memory behind an in-process gRPC server, for the gateway's tests: users, posts, comments
 * (with the visibility of their posts), mailer (which keeps the mails it is asked to send), search (which answers what
 * a test sets) and the health service. Each call's request id and user metadata are kept.
 */
public final class FakeBackend implements AutoCloseable {

    private static final Metadata.Key<String> REQUEST_ID = Metadata.Key.of("x-request-id",
            Metadata.ASCII_STRING_MARSHALLER);

    private static final Metadata.Key<String> USER = Metadata.Key.of("user", Metadata.ASCII_STRING_MARSHALLER);

    private static final Context.Key<String> CALLER = Context.key("user");

    /** A mail that the gateway asked mailer-svc to send. */
    public record SentMail(String template, String to, String data) {
    }

    public final FakeRecords<User> users = new FakeRecords<>(FakeBackend::fieldsOf);

    public final FakeRecords<Post> posts = new FakeRecords<>(FakeBackend::fieldsOf);

    public final FakeRecords<Comment> comments = new FakeRecords<>(FakeBackend::fieldsOf);

    public final List<SentMail> mails = new CopyOnWriteArrayList<>();

    public final List<String> requestIds = new CopyOnWriteArrayList<>();

    public final HealthStatusManager health = new HealthStatusManager();

    private volatile Supplier<SearchPayload> searchAnswer = SearchPayload::getDefaultInstance;

    private volatile SearchInput lastSearch;

    private final Server server;

    public FakeBackend(String name) throws IOException {
        ServerInterceptor metadata = new ServerInterceptor() {
            @Override
            public <Q, R> ServerCall.Listener<Q> interceptCall(ServerCall<Q, R> call, Metadata headers,
                    ServerCallHandler<Q, R> next) {
                String requestId = headers.get(REQUEST_ID);
                if (requestId != null) {
                    requestIds.add(requestId);
                }
                String user = headers.get(USER);
                Context context = user == null ? Context.current() : Context.current().withValue(CALLER, user);
                return Contexts.interceptCall(context, call, headers, next);
            }
        };
        this.server = InProcessServerBuilder.forName(name)
                .directExecutor()
                .addService(ServerInterceptors.intercept(new Users(), metadata))
                .addService(ServerInterceptors.intercept(new Posts(), metadata))
                .addService(ServerInterceptors.intercept(new Comments(), metadata))
                .addService(ServerInterceptors.intercept(new Mailer(), metadata))
                .addService(ServerInterceptors.intercept(new Search(), metadata))
                .addService(health.getHealthService())
                .build()
                .start();
    }

    /** Back to the state of a new backend: no records, no mails, every service serving. */
    public void reset() {
        users.clear();
        posts.clear();
        comments.clear();
        mails.clear();
        requestIds.clear();
        searchAnswer = SearchPayload::getDefaultInstance;
        lastSearch = null;
        health.setStatus("", HealthCheckResponse.ServingStatus.SERVING);
    }

    /** What search-svc answers from now on. */
    public void answerSearch(Supplier<SearchPayload> answer) {
        this.searchAnswer = answer;
    }

    public SearchInput lastSearch() {
        return lastSearch;
    }

    @Override
    public void close() {
        server.shutdownNow();
    }

    private static String now() {
        return Instant.now().toString();
    }

    private static String newId() {
        return UUID.randomUUID().toString();
    }

    private static Map<String, Object> fieldsOf(User user) {
        Map<String, Object> fields = new HashMap<>();
        fields.put("id", user.getId());
        fields.put("name", user.getName());
        fields.put("email", user.getEmail());
        fields.put("age", user.hasAge() ? user.getAge() : null);
        return fields;
    }

    private static Map<String, Object> fieldsOf(Post post) {
        Map<String, Object> fields = new HashMap<>();
        fields.put("id", post.getId());
        fields.put("title", post.getTitle());
        fields.put("body", post.hasBody() ? post.getBody() : null);
        fields.put("published", post.getPublished());
        fields.put("author", post.hasAuthor() ? post.getAuthor() : null);
        return fields;
    }

    private static Map<String, Object> fieldsOf(Comment comment) {
        Map<String, Object> fields = new HashMap<>();
        fields.put("id", comment.getId());
        fields.put("text", comment.getText());
        fields.put("author", comment.hasAuthor() ? comment.getAuthor() : null);
        fields.put("post", comment.hasPost() ? comment.getPost() : null);
        fields.put("postDraft", comment.getPostDraft());
        fields.put("postAuthor", comment.hasPostAuthor() ? comment.getPostAuthor() : null);
        return fields;
    }

    /** Answers a unary call with what {@code answer} returns, or the status it throws. */
    private static <T> void answer(StreamObserver<T> observer, Supplier<T> answer) {
        T value;
        try {
            value = answer.get();
        } catch (StatusRuntimeException e) {
            observer.onError(e);
            return;
        }
        observer.onNext(value);
        observer.onCompleted();
    }

    private static Count countOf(int count) {
        return Count.newBuilder().setCount(count).build();
    }

    private static void checkOwner(String author) {
        String caller = CALLER.get();
        if (caller == null || !caller.equals(author)) {
            throw Status.PERMISSION_DENIED.withDescription("You may only change your own records.")
                    .asRuntimeException();
        }
    }

    private final class Users extends UsersServiceGrpc.UsersServiceImplBase {

        @Override
        public void findMany(Query request, StreamObserver<FindUsersPayload> observer) {
            answer(observer, () -> {
                List<User> page = users.page(request);
                FindUsersPayload.Builder payload = FindUsersPayload.newBuilder();
                page.forEach(user -> payload.addEdges(UserEdge.newBuilder()
                        .setNode(user.toBuilder().clearPassword()).setCursor(user.getId())));
                return payload.setPageInfo(users.pageInfo(request, page.stream().map(User::getId).toList())).build();
            });
        }

        @Override
        public void findUnique(Id request, StreamObserver<User> observer) {
            answer(observer, () -> users.get(request.getId()).toBuilder().clearPassword().build());
        }

        @Override
        public void findFirst(Query request, StreamObserver<User> observer) {
            answer(observer, () -> {
                List<User> found = users.find(request.getWhere());
                if (found.isEmpty()) {
                    throw Status.NOT_FOUND.withDescription("Record not found.").asRuntimeException();
                }
                User user = found.get(0);
                if (request.getSelectList().isEmpty()) {
                    return user;
                }
                User.Builder selected = User.newBuilder().setId(user.getId());
                if (request.getSelectList().contains("password")) {
                    selected.setPassword(user.getPassword());
                }
                return selected.build();
            });
        }

        @Override
        public void count(Query request, StreamObserver<Count> observer) {
            answer(observer, () -> countOf(users.find(request.getWhere()).size()));
        }

        @Override
        public void create(CreateUserInput request, StreamObserver<User> observer) {
            answer(observer, () -> {
                checkEmailFree(request.getEmail(), null);
                User.Builder user = User.newBuilder()
                        .setId(newId()).setName(request.getName()).setEmail(request.getEmail())
                        .setPassword(request.getPassword()).setCreatedAt(now()).setUpdatedAt(now()).setVersion(1);
                if (request.hasAge()) {
                    user.setAge(request.getAge());
                }
                users.put(user.getId(), user.build());
                return user.build().toBuilder().clearPassword().build();
            });
        }

        @Override
        public void update(UpdateUserInput request, StreamObserver<User> observer) {
            answer(observer, () -> {
                User user = users.get(request.getId());
                User data = request.getData();
                User.Builder updated = user.toBuilder().setUpdatedAt(now()).setVersion(user.getVersion() + 1);
                if (data.hasName()) {
                    updated.setName(data.getName());
                }
                if (data.hasEmail()) {
                    checkEmailFree(data.getEmail(), user.getId());
                    updated.setEmail(data.getEmail());
                }
                if (data.hasPassword()) {
                    updated.setPassword(data.getPassword());
                }
                if (data.hasAge()) {
                    updated.setAge(data.getAge());
                }
                users.put(user.getId(), updated.build());
                return updated.build().toBuilder().clearPassword().build();
            });
        }

        @Override
        public void deleteMany(Query request, StreamObserver<Count> observer) {
            answer(observer, () -> countOf(users.delete(request.getWhere())));
        }

        private void checkEmailFree(String email, String except) {
            for (User user : users.all()) {
                if (user.getEmail().equals(email) && !user.getId().equals(except)) {
                    throw Status.ALREADY_EXISTS.withDescription("Email taken").asRuntimeException();
                }
            }
        }
    }

    private final class Posts extends PostsServiceGrpc.PostsServiceImplBase {

        @Override
        public void findMany(Query request, StreamObserver<FindPostsPayload> observer) {
            answer(observer, () -> page(request));
        }

        @Override
        public void findManyBatch(BatchQuery request, StreamObserver<FindPostsBatchPayload> observer) {
            answer(observer, () -> {
                FindPostsBatchPayload.Builder payload = FindPostsBatchPayload.newBuilder();
                for (String value : request.getValuesList()) {
                    payload.addResults(page(scoped(request, value)));
                }
                return payload.build();
            });
        }

        @Override
        public void findUnique(Id request, StreamObserver<Post> observer) {
            answer(observer, () -> posts.get(request.getId()));
        }

        @Override
        public void count(Query request, StreamObserver<Count> observer) {
            answer(observer, () -> countOf(posts.find(request.getWhere()).size()));
        }

        @Override
        public void create(CreatePostInput request, StreamObserver<Post> observer) {
            answer(observer, () -> {
                Post.Builder post = Post.newBuilder()
                        .setId(newId()).setTitle(request.getTitle()).setPublished(request.getPublished())
                        .setAuthor(request.getAuthor()).setCreatedAt(now()).setUpdatedAt(now()).setVersion(1);
                if (!request.getBody().isEmpty()) {
                    post.setBody(request.getBody());
                }
                posts.put(post.getId(), post.build());
                return post.build();
            });
        }

        @Override
        public void update(UpdatePostInput request, StreamObserver<Post> observer) {
            answer(observer, () -> {
                Post post = posts.get(request.getId());
                checkOwner(post.getAuthor());
                Post data = request.getData();
                Post.Builder updated = post.toBuilder().setUpdatedAt(now()).setVersion(post.getVersion() + 1);
                if (data.hasTitle()) {
                    updated.setTitle(data.getTitle());
                }
                if (data.hasBody()) {
                    updated.setBody(data.getBody());
                }
                if (data.hasPublished()) {
                    updated.setPublished(data.getPublished());
                }
                posts.put(post.getId(), updated.build());
                return updated.build();
            });
        }

        @Override
        public void deleteMany(Query request, StreamObserver<Count> observer) {
            answer(observer, () -> countOf(posts.delete(request.getWhere())));
        }

        private FindPostsPayload page(Query query) {
            List<Post> page = posts.page(query);
            FindPostsPayload.Builder payload = FindPostsPayload.newBuilder();
            page.forEach(post -> payload.addEdges(PostEdge.newBuilder().setNode(post).setCursor(post.getId())));
            return payload.setPageInfo(posts.pageInfo(query, page.stream().map(Post::getId).toList())).build();
        }
    }

    private final class Comments extends CommentsServiceGrpc.CommentsServiceImplBase {

        @Override
        public void findMany(Query request, StreamObserver<FindCommentsPayload> observer) {
            answer(observer, () -> page(request));
        }

        @Override
        public void findManyBatch(BatchQuery request, StreamObserver<FindCommentsBatchPayload> observer) {
            answer(observer, () -> {
                FindCommentsBatchPayload.Builder payload = FindCommentsBatchPayload.newBuilder();
                for (String value : request.getValuesList()) {
                    payload.addResults(page(scoped(request, value)));
                }
                return payload.build();
            });
        }

        @Override
        public void findUnique(Id request, StreamObserver<Comment> observer) {
            answer(observer, () -> comments.get(request.getId()));
        }

        @Override
        public void count(Query request, StreamObserver<Count> observer) {
            answer(observer, () -> countOf(comments.find(request.getWhere()).size()));
        }

        @Override
        public void create(CreateCommentInput request, StreamObserver<Comment> observer) {
            answer(observer, () -> {
                Comment.Builder comment = Comment.newBuilder()
                        .setId(newId()).setText(request.getText()).setAuthor(request.getAuthor())
                        .setPost(request.getPost()).setPostDraft(request.getPostDraft())
                        .setCreatedAt(now()).setUpdatedAt(now()).setVersion(1);
                if (!request.getPostAuthor().isEmpty()) {
                    comment.setPostAuthor(request.getPostAuthor());
                }
                comments.put(comment.getId(), comment.build());
                return comment.build();
            });
        }

        @Override
        public void update(UpdateCommentInput request, StreamObserver<Comment> observer) {
            answer(observer, () -> {
                Comment comment = comments.get(request.getId());
                checkOwner(comment.getAuthor());
                Comment.Builder updated = comment.toBuilder().setUpdatedAt(now()).setVersion(comment.getVersion() + 1);
                if (request.getData().hasText()) {
                    updated.setText(request.getData().getText());
                }
                comments.put(comment.getId(), updated.build());
                return updated.build();
            });
        }

        @Override
        public void deleteMany(Query request, StreamObserver<Count> observer) {
            answer(observer, () -> countOf(comments.delete(request.getWhere())));
        }

        @Override
        public void setPostVisibility(PostVisibility request, StreamObserver<Count> observer) {
            answer(observer, () -> {
                if (request.getPost().isEmpty() || request.getAuthor().isEmpty()) {
                    throw Status.INVALID_ARGUMENT.withDescription("Invalid data.").asRuntimeException();
                }
                int changed = 0;
                for (Comment comment : comments.all()) {
                    if (comment.getPost().equals(request.getPost())) {
                        comments.put(comment.getId(), comment.toBuilder()
                                .setPostDraft(request.getDraft()).setPostAuthor(request.getAuthor()).build());
                        changed++;
                    }
                }
                return countOf(changed);
            });
        }

        private FindCommentsPayload page(Query query) {
            List<Comment> page = comments.page(query);
            FindCommentsPayload.Builder payload = FindCommentsPayload.newBuilder();
            page.forEach(comment -> payload.addEdges(CommentEdge.newBuilder()
                    .setNode(comment).setCursor(comment.getId())));
            return payload.setPageInfo(comments.pageInfo(query, page.stream().map(Comment::getId).toList())).build();
        }
    }

    private final class Mailer extends MailerServiceGrpc.MailerServiceImplBase {

        @Override
        public void send(SendMailInput request, StreamObserver<SendMailPayload> observer) {
            answer(observer, () -> {
                mails.add(new SentMail(request.getTemplate(), request.getTo(), request.getData().toStringUtf8()));
                return SendMailPayload.newBuilder().setIsSent(true).build();
            });
        }
    }

    private final class Search extends SearchServiceGrpc.SearchServiceImplBase {

        @Override
        public void search(SearchInput request, StreamObserver<SearchPayload> observer) {
            lastSearch = request;
            answer(observer, searchAnswer);
        }
    }

    /** The query of a batch, for one of its values: its filter, and the batch's field equal to the value. */
    private static Query scoped(BatchQuery batch, String value) {
        String scope = "{\"" + batch.getField() + "\":\"" + value + "\"}";
        String where = batch.getQuery().getWhere().isEmpty()
                ? scope
                : "{\"AND\":[" + batch.getQuery().getWhere() + "," + scope + "]}";
        return batch.getQuery().toBuilder().setWhere(where).build();
    }
}
