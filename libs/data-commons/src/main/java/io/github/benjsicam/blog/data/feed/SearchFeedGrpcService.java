package io.github.benjsicam.blog.data.feed;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import io.github.benjsicam.blog.grpc.ServiceException;
import io.github.benjsicam.blog.proto.search.AckChangesInput;
import io.github.benjsicam.blog.proto.search.AckChangesPayload;
import io.github.benjsicam.blog.proto.search.ListChangesInput;
import io.github.benjsicam.blog.proto.search.ListChangesPayload;
import io.github.benjsicam.blog.proto.search.QueueReindexInput;
import io.github.benjsicam.blog.proto.search.QueueReindexPayload;
import io.github.benjsicam.blog.proto.search.SearchChange;
import io.github.benjsicam.blog.proto.search.SearchDocument;
import io.github.benjsicam.blog.proto.search.SearchFeedServiceGrpc;
import io.grpc.stub.StreamObserver;

/**
 * The search feed that search-svc follows: the changes to the service's searchable records, each with its record as
 * it is now. search-svc reads the queue in order, indexes the records, and only then takes their changes off it, so
 * that every change is indexed at least once.
 */
public class SearchFeedGrpcService extends SearchFeedServiceGrpc.SearchFeedServiceImplBase {

    /** The page sizes of listChanges. */
    public static final int DEFAULT_PAGE_SIZE = 100;

    public static final int MAX_PAGE_SIZE = 1000;

    private final SearchOutbox outbox;

    private final SearchSource source;

    public SearchFeedGrpcService(SearchOutbox outbox, SearchSource source) {
        this.outbox = outbox;
        this.source = source;
    }

    /**
     * The oldest changes not yet acknowledged, each with its record as it is now. The record is read after its change,
     * so it is never older than the change: a change that a later one overtook is indexed with the later record, which
     * the later change then indexes again.
     */
    @Override
    public void listChanges(ListChangesInput request, StreamObserver<ListChangesPayload> responseObserver) {
        int pageSize = request.getPageSize();
        if (pageSize < 0 || pageSize > MAX_PAGE_SIZE) {
            throw ServiceException.invalidArgument("The page size must be between 1 and 1000.");
        }

        List<SearchOutbox.QueuedChange> queued = outbox.oldest(pageSize == 0 ? DEFAULT_PAGE_SIZE : pageSize);
        ListChangesPayload.Builder payload = ListChangesPayload.newBuilder();

        if (!queued.isEmpty()) {
            Set<UUID> ids = new LinkedHashSet<>();
            queued.forEach(change -> ids.add(change.record()));
            Map<UUID, SearchDocument> documents = source.load(ids);

            for (SearchOutbox.QueuedChange change : queued) {
                SearchChange.Builder searchChange = SearchChange.newBuilder()
                        .setSequence(change.sequence())
                        .setId(change.record().toString());
                SearchDocument document = documents.get(change.record());
                if (document != null) {
                    searchChange.setDocument(document);
                }
                payload.addChanges(searchChange);
            }
        }

        responseObserver.onNext(payload.build());
        responseObserver.onCompleted();
    }

    @Override
    public void ackChanges(AckChangesInput request, StreamObserver<AckChangesPayload> responseObserver) {
        if (request.getSequencesCount() > MAX_PAGE_SIZE) {
            throw ServiceException.invalidArgument("Too many sequences.");
        }
        outbox.acknowledge(request.getSequencesList());
        responseObserver.onNext(AckChangesPayload.getDefaultInstance());
        responseObserver.onCompleted();
    }

    @Override
    public void queueReindex(QueueReindexInput request, StreamObserver<QueueReindexPayload> responseObserver) {
        long lastSequence = outbox.queueAll(source.table());
        responseObserver.onNext(QueueReindexPayload.newBuilder().setLastSequence(lastSequence).build());
        responseObserver.onCompleted();
    }
}
