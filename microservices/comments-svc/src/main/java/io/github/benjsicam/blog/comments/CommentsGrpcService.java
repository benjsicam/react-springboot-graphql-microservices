package io.github.benjsicam.blog.comments;

import java.util.List;

import io.github.benjsicam.blog.data.paging.Page;
import io.github.benjsicam.blog.data.query.QueryArgs;
import io.github.benjsicam.blog.grpc.Callers;
import io.github.benjsicam.blog.grpc.ErrorMessages;
import io.github.benjsicam.blog.grpc.ServiceException;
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
import io.grpc.stub.StreamObserver;
import org.springframework.grpc.server.service.GrpcService;

/** The comments' RPCs: Prisma-style queries (see {@link QueryArgs}) and writes. */
@GrpcService
public class CommentsGrpcService extends CommentsServiceGrpc.CommentsServiceImplBase {

    private final CommentStore comments;

    public CommentsGrpcService(CommentStore comments) {
        this.comments = comments;
    }

    @Override
    public void findMany(Query request, StreamObserver<FindCommentsPayload> responseObserver) {
        reply(responseObserver, toPayload(comments.findMany(QueryArgs.from(request))));
    }

    /** A page of comments for each value of the batch's field, in the order of the values. */
    @Override
    public void findManyBatch(BatchQuery request, StreamObserver<FindCommentsBatchPayload> responseObserver) {
        List<Page<Comment>> pages = comments.findManyBatch(QueryArgs.from(request.getQuery()), request.getField(),
                request.getValuesList());
        FindCommentsBatchPayload.Builder payload = FindCommentsBatchPayload.newBuilder();
        pages.forEach(page -> payload.addResults(toPayload(page)));
        reply(responseObserver, payload.build());
    }

    @Override
    public void findUnique(Id request, StreamObserver<Comment> responseObserver) {
        reply(responseObserver, comments.findUnique(request.getId()).orElseThrow(ServiceException::notFound));
    }

    @Override
    public void findFirst(Query request, StreamObserver<Comment> responseObserver) {
        QueryArgs args = QueryArgs.from(request);
        reply(responseObserver,
                comments.findFirst(args.where(), args.select()).orElseThrow(ServiceException::notFound));
    }

    @Override
    public void count(Query request, StreamObserver<Count> responseObserver) {
        long count = comments.count(QueryArgs.parseWhere(request.getWhere()));
        reply(responseObserver, Count.newBuilder().setCount(Math.toIntExact(count)).build());
    }

    @Override
    public void create(CreateCommentInput request, StreamObserver<Comment> responseObserver) {
        reply(responseObserver, comments.create(request));
    }

    /** Only the comment's author may update it: the user that the call's metadata names. */
    @Override
    public void update(UpdateCommentInput request, StreamObserver<Comment> responseObserver) {
        Comment comment = comments.findUnique(request.getId()).orElseThrow(ServiceException::notFound);
        if (!comment.hasAuthor() || !comment.getAuthor().equals(Callers.currentUser())) {
            throw ServiceException.permissionDenied();
        }
        reply(responseObserver, comments.update(request.getId(), request.getData()));
    }

    @Override
    public void deleteMany(Query request, StreamObserver<Count> responseObserver) {
        int count = comments.deleteMany(QueryArgs.parseWhere(request.getWhere()));
        reply(responseObserver, Count.newBuilder().setCount(count).build());
    }

    /** Records on every comment of a post whether the post is a draft, and who wrote it. */
    @Override
    public void setPostVisibility(PostVisibility request, StreamObserver<Count> responseObserver) {
        if (request.getPost().isEmpty() || request.getAuthor().isEmpty()) {
            throw ServiceException.invalidArgument(ErrorMessages.INVALID_DATA);
        }
        int count = comments.setPostVisibility(request.getPost(), request.getDraft(), request.getAuthor());
        reply(responseObserver, Count.newBuilder().setCount(count).build());
    }

    private static FindCommentsPayload toPayload(Page<Comment> page) {
        FindCommentsPayload.Builder payload = FindCommentsPayload.newBuilder()
                .setPageInfo(page.pageInfo().toProto());
        page.edges().forEach(edge -> payload.addEdges(CommentEdge.newBuilder()
                .setNode(edge.node())
                .setCursor(edge.cursor())));
        return payload.build();
    }

    private static <T> void reply(StreamObserver<T> responseObserver, T response) {
        responseObserver.onNext(response);
        responseObserver.onCompleted();
    }
}
