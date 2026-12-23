package io.github.benjsicam.blog.search.index;

import java.util.List;
import java.util.concurrent.TimeUnit;

import io.github.benjsicam.blog.proto.search.AckChangesInput;
import io.github.benjsicam.blog.proto.search.ListChangesInput;
import io.github.benjsicam.blog.proto.search.QueueReindexInput;
import io.github.benjsicam.blog.proto.search.SearchChange;
import io.github.benjsicam.blog.proto.search.SearchFeedServiceGrpc;

/**
 * A feed over gRPC. Each call has a deadline, so that a service that hangs fails the call, which is tried again,
 * instead of holding the feed.
 */
public class GrpcFeedClient implements FeedClient {

    /** How long a call may take: a reindex queues every record of a service in one statement. */
    public static final long TIMEOUT_SECONDS = 30;

    private final SearchFeedServiceGrpc.SearchFeedServiceBlockingStub stub;

    public GrpcFeedClient(SearchFeedServiceGrpc.SearchFeedServiceBlockingStub stub) {
        this.stub = stub;
    }

    @Override
    public List<SearchChange> listChanges(int pageSize) {
        return withDeadline().listChanges(ListChangesInput.newBuilder().setPageSize(pageSize).build())
                .getChangesList();
    }

    @Override
    public void ackChanges(List<Long> sequences) {
        withDeadline().ackChanges(AckChangesInput.newBuilder().addAllSequences(sequences).build());
    }

    @Override
    public long queueReindex() {
        return withDeadline().queueReindex(QueueReindexInput.getDefaultInstance()).getLastSequence();
    }

    private SearchFeedServiceGrpc.SearchFeedServiceBlockingStub withDeadline() {
        return stub.withDeadlineAfter(TIMEOUT_SECONDS, TimeUnit.SECONDS);
    }
}
