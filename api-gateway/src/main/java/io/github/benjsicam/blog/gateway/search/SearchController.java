package io.github.benjsicam.blog.gateway.search;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import graphql.schema.DataFetchingEnvironment;
import io.github.benjsicam.blog.gateway.auth.RateLimit;
import io.github.benjsicam.blog.gateway.auth.RateLimiter;
import io.github.benjsicam.blog.gateway.auth.RequestSession;
import io.github.benjsicam.blog.gateway.comments.CommentVisibility;
import io.github.benjsicam.blog.gateway.graphql.ApiException;
import io.github.benjsicam.blog.gateway.graphql.ErrorCode;
import io.github.benjsicam.blog.gateway.graphql.ErrorMessages;
import io.github.benjsicam.blog.gateway.graphql.InputLimits;
import io.github.benjsicam.blog.gateway.graphql.Scalars;
import io.github.benjsicam.blog.gateway.loaders.Loaders;
import io.github.benjsicam.blog.gateway.query.PageInfoModel;
import io.github.benjsicam.blog.gateway.search.SearchModels.Highlight;
import io.github.benjsicam.blog.gateway.search.SearchModels.HighlightPart;
import io.github.benjsicam.blog.gateway.search.SearchModels.SearchConnection;
import io.github.benjsicam.blog.gateway.search.SearchModels.SearchEdge;
import io.github.benjsicam.blog.proto.search.RecordType;
import io.github.benjsicam.blog.proto.search.SearchHit;
import io.github.benjsicam.blog.proto.search.SearchInput;
import io.github.benjsicam.blog.proto.search.SearchPayload;
import io.github.benjsicam.blog.proto.search.SearchServiceGrpc.SearchServiceBlockingStub;
import io.github.benjsicam.blog.proto.search.SearchSort;
import io.github.benjsicam.blog.proto.user.User;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.stereotype.Controller;

/**
 * The search of posts, comments and users (by name), through search-svc: sign-in is optional, and a draft and its
 * comments are found by their author only. Only search fails while OpenSearch or search-svc is down: the rest of the
 * API does not need them.
 */
@Controller
public class SearchController {

    private static final Logger log = LoggerFactory.getLogger(SearchController.class);

    /** The page size of a search without {@code first}, and the largest one. */
    public static final int DEFAULT_PAGE_SIZE = 20;

    public static final int MAX_PAGE_SIZE = 50;

    private static final Map<String, RecordType> RECORD_TYPES = Map.of(
            "post", RecordType.RECORD_TYPE_POST,
            "comment", RecordType.RECORD_TYPE_COMMENT,
            "user", RecordType.RECORD_TYPE_USER);

    private final SearchServiceBlockingStub searchService;

    private final RateLimiter rateLimiter;

    public SearchController(SearchServiceBlockingStub searchService, RateLimiter rateLimiter) {
        this.searchService = searchService;
        this.rateLimiter = rateLimiter;
    }

    @QueryMapping
    public CompletableFuture<SearchConnection> search(@Argument String q, @Argument List<String> types,
            @Argument String author, @Argument Instant from, @Argument Instant to, @Argument String sort,
            @Argument Integer first, @Argument String after,
            @ContextValue(RequestSession.CONTEXT_KEY) RequestSession session, DataFetchingEnvironment environment) {
        String query = q.trim();
        InputLimits.checkLength("q", query, 1, InputLimits.SEARCH_QUERY_MAX_LENGTH);
        int size = first == null ? DEFAULT_PAGE_SIZE : first;
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw ApiException.userInput(ErrorMessages.searchPageSizeOutOfRange(MAX_PAGE_SIZE));
        }
        String viewerId = session.optionalUser().map(User::getId).orElse(null);

        rateLimiter.consume(RateLimit.SEARCH_PER_IP.hit(session.clientAddress()));

        SearchInput.Builder input = SearchInput.newBuilder()
                .setQuery(query)
                .setSort("newest".equals(sort) ? SearchSort.SEARCH_SORT_NEWEST : SearchSort.SEARCH_SORT_RELEVANCE)
                .setFirst(size);
        if (types != null) {
            types.forEach(type -> input.addTypes(RECORD_TYPES.get(type)));
        }
        if (author != null) {
            input.setAuthor(author);
        }
        if (from != null) {
            input.setFrom(Scalars.formatDateTime(from));
        }
        if (to != null) {
            input.setTo(Scalars.formatDateTime(to));
        }
        if (after != null) {
            input.setAfter(after);
        }
        if (viewerId != null) {
            input.setViewer(viewerId);
        }

        SearchPayload payload = search(input.build());
        List<SearchHit> hits = payload.getHitsList();

        // Every load starts before any is awaited, so that each loader batches the ids of its type into one call
        List<CompletableFuture<Object>> nodes = new ArrayList<>();
        for (SearchHit hit : hits) {
            nodes.add(node(hit, viewerId, environment));
        }

        return CompletableFuture.allOf(nodes.toArray(new CompletableFuture<?>[0])).thenApply(loaded -> {
            List<SearchEdge> edges = new ArrayList<>();
            for (int i = 0; i < hits.size(); i++) {
                Object node = nodes.get(i).join();
                if (node != null) {
                    edges.add(edgeOf(hits.get(i), node));
                }
            }
            // The cursors are those of the hits searched, shown or not, so that the next page starts after them
            PageInfoModel pageInfo = new PageInfoModel(
                    hits.isEmpty() ? "" : hits.get(0).getCursor(),
                    hits.isEmpty() ? "" : hits.get(hits.size() - 1).getCursor(),
                    payload.getHasNextPage(),
                    after != null && !after.isEmpty());
            // The hits left out are not counted either, so that a search whose records fit on one page counts what it
            // shows, and a record the viewer may not see adds nothing to the count
            long totalCount = Math.max(0, payload.getTotalCount() - (hits.size() - edges.size()));
            return new SearchConnection(edges, pageInfo, (int) Math.min(totalCount, Integer.MAX_VALUE));
        });
    }

    private SearchPayload search(SearchInput input) {
        try {
            return searchService.search(input);
        } catch (StatusRuntimeException e) {
            Status.Code code = e.getStatus().getCode();
            if (code == Status.Code.UNAVAILABLE || code == Status.Code.DEADLINE_EXCEEDED) {
                log.atWarn().setCause(e).log("Search is unavailable");
                throw new ApiException(ErrorCode.SERVICE_UNAVAILABLE, ErrorMessages.SEARCH_UNAVAILABLE);
            }
            throw e;
        }
    }

    /**
     * The record of a hit, read through the operation's loaders (one call per type), or null when it is left out. The
     * index can be a moment behind the records: a record deleted since is left out, and so is one that the viewer may
     * no longer see, as every other read of posts and comments checks.
     */
    private static CompletableFuture<Object> node(SearchHit hit, String viewerId, DataFetchingEnvironment environment) {
        CompletableFuture<Object> node = switch (hit.getType()) {
            case RECORD_TYPE_POST -> Loaders.post(environment, hit.getId())
                    .thenApply(post -> post.isVisibleTo(viewerId) ? post : null);
            case RECORD_TYPE_COMMENT -> Loaders.comment(environment, hit.getId())
                    .thenApply(comment -> CommentVisibility.isVisibleTo(comment, viewerId) ? comment : null);
            case RECORD_TYPE_USER -> Loaders.user(environment, hit.getId()).thenApply(user -> user);
            default -> CompletableFuture.completedFuture(null);
        };
        return node.exceptionallyCompose(error -> {
            if (isMissing(error)) {
                return CompletableFuture.completedFuture(null);
            }
            return CompletableFuture.failedFuture(error);
        });
    }

    /** Whether a loader's error is that the record does not exist (any longer). */
    private static boolean isMissing(Throwable error) {
        Throwable cause = error.getCause() != null ? error.getCause() : error;
        return cause instanceof ApiException api && api.code() == ErrorCode.NOT_FOUND;
    }

    private static SearchEdge edgeOf(SearchHit hit, Object node) {
        List<Highlight> highlights = hit.getHighlightsList().stream()
                .map(highlight -> new Highlight(highlight.getField(), highlight.getPartsList().stream()
                        .map(part -> new HighlightPart(part.getMatch(), part.getText()))
                        .toList()))
                .toList();
        return new SearchEdge(hit.getCursor(), highlights, node, hit.getScore());
    }
}
