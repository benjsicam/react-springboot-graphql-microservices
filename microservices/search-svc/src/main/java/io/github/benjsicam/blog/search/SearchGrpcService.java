package io.github.benjsicam.blog.search;

import io.github.benjsicam.blog.proto.search.SearchInput;
import io.github.benjsicam.blog.proto.search.SearchPayload;
import io.github.benjsicam.blog.proto.search.SearchServiceGrpc;
import io.github.benjsicam.blog.search.index.SearchIndex;
import io.github.benjsicam.blog.search.query.SearchQueries;
import io.github.benjsicam.blog.search.query.SearchQuery;
import io.github.benjsicam.blog.search.query.SearchRequests;
import io.github.benjsicam.blog.search.query.SearchResults;
import io.grpc.stub.StreamObserver;
import org.springframework.grpc.server.service.GrpcService;

/**
 * The SearchService: a page of the posts, comments and users (by name) that a query finds, and that the viewer may
 * see (see {@link SearchRequests}). An index that cannot be searched (OpenSearch down, or the index not created yet) is
 * UNAVAILABLE.
 */
@GrpcService
public class SearchGrpcService extends SearchServiceGrpc.SearchServiceImplBase {

    private final SearchIndex index;

    public SearchGrpcService(SearchIndex index) {
        this.index = index;
    }

    @Override
    public void search(SearchInput request, StreamObserver<SearchPayload> responseObserver) {
        SearchQuery query = SearchQueries.parse(request);
        SearchPayload payload = SearchResults.toPayload(query,
                index.openSearch().search(index.alias(), SearchRequests.body(query)));
        responseObserver.onNext(payload);
        responseObserver.onCompleted();
    }
}
