package io.github.benjsicam.blog.users;

import io.github.benjsicam.blog.data.paging.Page;
import io.github.benjsicam.blog.data.query.QueryArgs;
import io.github.benjsicam.blog.grpc.ServiceException;
import io.github.benjsicam.blog.proto.commons.Count;
import io.github.benjsicam.blog.proto.commons.Id;
import io.github.benjsicam.blog.proto.commons.Query;
import io.github.benjsicam.blog.proto.user.CreateUserInput;
import io.github.benjsicam.blog.proto.user.FindUsersPayload;
import io.github.benjsicam.blog.proto.user.UpdateUserInput;
import io.github.benjsicam.blog.proto.user.User;
import io.github.benjsicam.blog.proto.user.UserEdge;
import io.github.benjsicam.blog.proto.user.UsersServiceGrpc;
import io.grpc.stub.StreamObserver;
import org.springframework.grpc.server.service.GrpcService;

/** The users' RPCs: Prisma-style queries (see {@link QueryArgs}) and writes. */
@GrpcService
public class UsersGrpcService extends UsersServiceGrpc.UsersServiceImplBase {

    private final UserStore users;

    public UsersGrpcService(UserStore users) {
        this.users = users;
    }

    @Override
    public void findMany(Query request, StreamObserver<FindUsersPayload> responseObserver) {
        reply(responseObserver, toPayload(users.findMany(QueryArgs.from(request))));
    }

    @Override
    public void findUnique(Id request, StreamObserver<User> responseObserver) {
        reply(responseObserver, users.findUnique(request.getId()).orElseThrow(ServiceException::notFound));
    }

    @Override
    public void findFirst(Query request, StreamObserver<User> responseObserver) {
        QueryArgs args = QueryArgs.from(request);
        reply(responseObserver, users.findFirst(args.where(), args.select()).orElseThrow(ServiceException::notFound));
    }

    @Override
    public void count(Query request, StreamObserver<Count> responseObserver) {
        long count = users.count(QueryArgs.parseWhere(request.getWhere()));
        reply(responseObserver, Count.newBuilder().setCount(Math.toIntExact(count)).build());
    }

    @Override
    public void create(CreateUserInput request, StreamObserver<User> responseObserver) {
        reply(responseObserver, users.create(request));
    }

    @Override
    public void update(UpdateUserInput request, StreamObserver<User> responseObserver) {
        reply(responseObserver, users.update(request.getId(), request.getData()));
    }

    @Override
    public void deleteMany(Query request, StreamObserver<Count> responseObserver) {
        int count = users.deleteMany(QueryArgs.parseWhere(request.getWhere()));
        reply(responseObserver, Count.newBuilder().setCount(count).build());
    }

    private static FindUsersPayload toPayload(Page<User> page) {
        FindUsersPayload.Builder payload = FindUsersPayload.newBuilder().setPageInfo(page.pageInfo().toProto());
        page.edges().forEach(edge -> payload.addEdges(UserEdge.newBuilder()
                .setNode(edge.node())
                .setCursor(edge.cursor())));
        return payload.build();
    }

    private static <T> void reply(StreamObserver<T> responseObserver, T response) {
        responseObserver.onNext(response);
        responseObserver.onCompleted();
    }
}
