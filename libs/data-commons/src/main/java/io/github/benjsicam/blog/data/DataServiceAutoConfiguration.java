package io.github.benjsicam.blog.data;

import java.time.Duration;

import io.github.benjsicam.blog.data.cache.EntityCache;
import io.github.benjsicam.blog.data.feed.SearchFeedGrpcService;
import io.github.benjsicam.blog.data.feed.SearchOutbox;
import io.github.benjsicam.blog.data.feed.SearchSource;
import io.lettuce.core.ClientOptions;
import io.lettuce.core.SocketOptions;
import io.lettuce.core.TimeoutOptions;
import io.lettuce.core.tracing.LettuceObservationContext;
import io.micrometer.observation.ObservationPredicate;
import net.ttddyy.observation.tracing.DataSourceBaseContext;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.data.redis.autoconfigure.LettuceClientConfigurationBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;

/** The setup that every database-backed microservice shares. */
@AutoConfiguration
@EnableConfigurationProperties(DataServiceProperties.class)
public class DataServiceAutoConfiguration {

    /** How long the read cache may take to answer before a read goes to the database instead. */
    static final Duration CACHE_TIMEOUT = Duration.ofMillis(500);

    @Bean
    EntityCache entityCache(StringRedisTemplate redis, DataServiceProperties properties, Environment environment) {
        String service = environment.getProperty("spring.application.name", "service");
        return new EntityCache(redis, service + ":", properties.cacheTtl());
    }

    @Bean
    SearchOutbox searchOutbox(JdbcClient jdbc, DataServiceProperties properties) {
        return new SearchOutbox(jdbc, properties.schema());
    }

    /** The search feed of the service's searchable records, when it has some. */
    @Bean
    @ConditionalOnBean(SearchSource.class)
    SearchFeedGrpcService searchFeedGrpcService(SearchOutbox outbox, SearchSource source) {
        return new SearchFeedGrpcService(outbox, source);
    }

    @Bean
    DataExceptionTranslator dataExceptionTranslator() {
        return new DataExceptionTranslator();
    }

    /**
     * A cache that is slow to answer is skipped, not waited for: commands fail at once while Redis is disconnected
     * (rather than queue until it is back), and after {@link #CACHE_TIMEOUT} otherwise.
     */
    @Bean
    LettuceClientConfigurationBuilderCustomizer failFastCache() {
        return builder -> builder.commandTimeout(CACHE_TIMEOUT).clientOptions(ClientOptions.builder()
                .disconnectedBehavior(ClientOptions.DisconnectedBehavior.REJECT_COMMANDS)
                .socketOptions(SocketOptions.builder().connectTimeout(CACHE_TIMEOUT).build())
                .timeoutOptions(TimeoutOptions.enabled(CACHE_TIMEOUT))
                .build());
    }

    /**
     * SQL statements and Redis commands are traced within a call only: those of untraced calls (health checks, the
     * search feed's polls) and of background work would each start a trace of their own.
     */
    @Bean
    ObservationPredicate queriesTracedWithinCalls() {
        return (name, context) -> !(context instanceof DataSourceBaseContext || context instanceof LettuceObservationContext)
                || context.getParentObservation() != null;
    }
}
