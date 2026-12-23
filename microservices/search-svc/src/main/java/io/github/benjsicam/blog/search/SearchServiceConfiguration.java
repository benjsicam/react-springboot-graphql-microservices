package io.github.benjsicam.blog.search;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Set;

import io.github.benjsicam.blog.grpc.ServiceException;
import io.github.benjsicam.blog.grpc.server.ExceptionTranslator;
import io.github.benjsicam.blog.proto.search.RecordType;
import io.github.benjsicam.blog.proto.search.SearchFeedServiceGrpc;
import io.github.benjsicam.blog.search.index.Feed;
import io.github.benjsicam.blog.search.index.GrpcFeedClient;
import io.github.benjsicam.blog.search.index.Indexer;
import io.github.benjsicam.blog.search.index.SearchIndex;
import io.github.benjsicam.blog.search.opensearch.OpenSearchClient;
import io.github.benjsicam.blog.search.opensearch.OpenSearchUnavailableException;
import io.grpc.Status;
import io.micrometer.core.instrument.binder.grpc.GrpcClientObservationContext;
import io.micrometer.observation.ObservationPredicate;
import io.micrometer.observation.ObservationRegistry;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.grpc.client.GrpcChannelFactory;
import tools.jackson.databind.json.JsonMapper;

@Configuration(proxyBeanMethods = false)
public class SearchServiceConfiguration {

    /** The feeds' calls that come every second or so, mostly to find nothing: not traced. */
    private static final Set<String> QUIET_FEED_METHODS = Set.of("search.SearchFeedService/listChanges");

    @Bean
    OpenSearchClient openSearchClient(SearchProperties properties, JsonMapper json, ObservationRegistry observations) {
        return new OpenSearchClient(properties.opensearchUrl(), properties.opensearchUsername(),
                properties.opensearchPassword(), json, observations);
    }

    @Bean
    SearchIndex searchIndex(OpenSearchClient openSearch, SearchProperties properties, JsonMapper json)
            throws IOException {
        try (InputStream definition = new ClassPathResource("search/index.json").getInputStream()) {
            return new SearchIndex(openSearch, properties.index(), json.readTree(definition));
        }
    }

    /**
     * The services whose records are indexed, each with its search feed: the channels named users, posts and
     * comments (spring.grpc.client.channel.*).
     */
    @Bean
    @ConditionalOnBooleanProperty(name = "blog.search.indexing", matchIfMissing = true)
    Indexer indexer(SearchIndex index, GrpcChannelFactory channels, SearchProperties properties,
            ObservationRegistry observations) {
        List<Feed> feeds = List.of(
                feed(RecordType.RECORD_TYPE_USER, channels, "users"),
                feed(RecordType.RECORD_TYPE_POST, channels, "posts"),
                feed(RecordType.RECORD_TYPE_COMMENT, channels, "comments"));
        return new Indexer(index, feeds, properties.pollInterval(), observations);
    }

    private static Feed feed(RecordType type, GrpcChannelFactory channels, String channel) {
        return new Feed(type, new GrpcFeedClient(SearchFeedServiceGrpc.newBlockingStub(channels.createChannel(channel))));
    }

    /** OpenSearch answers: without it, searches fail. Health checks of the whole server and of the SearchService. */
    @Bean
    HealthIndicator openSearchHealthIndicator(OpenSearchClient openSearch) {
        return () -> {
            try {
                openSearch.ping();
                return Health.up().build();
            } catch (RuntimeException exception) {
                return Health.down().withDetail("error", exception.getClass().getSimpleName()).build();
            }
        };
    }

    /** OpenSearch that cannot be reached, or has no index yet: UNAVAILABLE, which a caller may retry. */
    @Bean
    ExceptionTranslator openSearchExceptionTranslator() {
        return exception -> exception instanceof OpenSearchUnavailableException
                ? new ServiceException(Status.Code.UNAVAILABLE, SearchErrors.UNAVAILABLE)
                : null;
    }

    @Bean
    ObservationPredicate quietFeedCallsUntraced() {
        return (name, context) -> !(context instanceof GrpcClientObservationContext grpcContext
                && QUIET_FEED_METHODS.contains(grpcContext.getFullMethodName()));
    }
}
