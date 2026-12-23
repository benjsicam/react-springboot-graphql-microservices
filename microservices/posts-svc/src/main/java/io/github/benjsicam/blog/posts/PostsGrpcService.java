package io.github.benjsicam.blog.posts;

import java.util.List;

import io.github.benjsicam.blog.data.paging.Page;
import io.github.benjsicam.blog.data.query.QueryArgs;
import io.github.benjsicam.blog.grpc.Callers;
import io.github.benjsicam.blog.grpc.ServiceException;
import io.github.benjsicam.blog.proto.commons.BatchQuery;
import io.github.benjsicam.blog.proto.commons.Count;
import io.github.benjsicam.blog.proto.commons.Id;
import io.github.benjsicam.blog.proto.commons.Query;
import io.github.benjsicam.blog.proto.post.CreatePostInput;
import io.github.benjsicam.blog.proto.post.FindPostsBatchPayload;
import io.github.benjsicam.blog.proto.post.FindPostsPayload;
import io.github.benjsicam.blog.proto.post.Post;
import io.github.benjsicam.blog.proto.post.PostEdge;
import io.github.benjsicam.blog.proto.post.PostsServiceGrpc;
import io.github.benjsicam.blog.proto.post.UpdatePostInput;
import io.grpc.stub.StreamObserver;
import org.springframework.grpc.server.service.GrpcService;

/** The posts' RPCs: Prisma-style queries (see {@link QueryArgs}) and writes. */
@GrpcService
public class PostsGrpcService extends PostsServiceGrpc.PostsServiceImplBase {

    private final PostStore posts;

    public PostsGrpcService(PostStore posts) {
        this.posts = posts;
    }

    @Override
    public void findMany(Query request, StreamObserver<FindPostsPayload> responseObserver) {
        reply(responseObserver, toPayload(posts.findMany(QueryArgs.from(request))));
    }

    /** A page of posts for each value of the batch's field, in the order of the values. */
    @Override
    public void findManyBatch(BatchQuery request, StreamObserver<FindPostsBatchPayload> responseObserver) {
        List<Page<Post>> pages = posts.findManyBatch(QueryArgs.from(request.getQuery()), request.getField(),
                request.getValuesList());
        FindPostsBatchPayload.Builder payload = FindPostsBatchPayload.newBuilder();
        pages.forEach(page -> payload.addResults(toPayload(page)));
        reply(responseObserver, payload.build());
    }

    @Override
    public void findUnique(Id request, StreamObserver<Post> responseObserver) {
        reply(responseObserver, posts.findUnique(request.getId()).orElseThrow(ServiceException::notFound));
    }

    @Override
    public void findFirst(Query request, StreamObserver<Post> responseObserver) {
        QueryArgs args = QueryArgs.from(request);
        reply(responseObserver, posts.findFirst(args.where(), args.select()).orElseThrow(ServiceException::notFound));
    }

    @Override
    public void count(Query request, StreamObserver<Count> responseObserver) {
        long count = posts.count(QueryArgs.parseWhere(request.getWhere()));
        reply(responseObserver, Count.newBuilder().setCount(Math.toIntExact(count)).build());
    }

    @Override
    public void create(CreatePostInput request, StreamObserver<Post> responseObserver) {
        reply(responseObserver, posts.create(request));
    }

    /** Only the post's author may update it: the user that the call's metadata names. */
    @Override
    public void update(UpdatePostInput request, StreamObserver<Post> responseObserver) {
        Post post = posts.findUnique(request.getId()).orElseThrow(ServiceException::notFound);
        if (!post.hasAuthor() || !post.getAuthor().equals(Callers.currentUser())) {
            throw ServiceException.permissionDenied();
        }
        reply(responseObserver, posts.update(request.getId(), request.getData()));
    }

    @Override
    public void deleteMany(Query request, StreamObserver<Count> responseObserver) {
        int count = posts.deleteMany(QueryArgs.parseWhere(request.getWhere()));
        reply(responseObserver, Count.newBuilder().setCount(count).build());
    }

    private static FindPostsPayload toPayload(Page<Post> page) {
        FindPostsPayload.Builder payload = FindPostsPayload.newBuilder().setPageInfo(page.pageInfo().toProto());
        page.edges().forEach(edge -> payload.addEdges(PostEdge.newBuilder()
                .setNode(edge.node())
                .setCursor(edge.cursor())));
        return payload.build();
    }

    private static <T> void reply(StreamObserver<T> responseObserver, T response) {
        responseObserver.onNext(response);
        responseObserver.onCompleted();
    }
}
