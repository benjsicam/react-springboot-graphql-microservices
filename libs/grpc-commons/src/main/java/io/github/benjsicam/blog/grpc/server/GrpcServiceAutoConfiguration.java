package io.github.benjsicam.blog.grpc.server;

import java.util.Set;

import io.micrometer.core.instrument.binder.grpc.GrpcServerObservationContext;
import io.micrometer.observation.ObservationPredicate;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.grpc.server.GlobalServerInterceptor;

/** The gRPC server setup that every microservice shares. */
@AutoConfiguration
public class GrpcServiceAutoConfiguration {

    /**
     * The calls that come every few seconds, mostly to find nothing: health checks, and search-svc's reads of the search
     * feeds. They are logged at debug level and not traced.
     */
    public static final Set<String> QUIET_METHODS = Set.of(
            "grpc.health.v1.Health/Check",
            "grpc.health.v1.Health/Watch",
            "search.SearchFeedService/listChanges");

    @Bean
    @GlobalServerInterceptor
    // The outermost interceptor, so that it logs the status that the exception handler answered with
    @Order(Ordered.HIGHEST_PRECEDENCE)
    CallLoggingInterceptor callLoggingInterceptor() {
        return new CallLoggingInterceptor(QUIET_METHODS);
    }

    @Bean
    @GlobalServerInterceptor
    CallerInterceptor callerInterceptor() {
        return new CallerInterceptor();
    }

    @Bean
    ServiceExceptionHandler serviceExceptionHandler(ObjectProvider<ExceptionTranslator> translators) {
        return new ServiceExceptionHandler(translators.orderedStream().toList());
    }

    /** Leaves the quiet calls out of the traces. */
    @Bean
    ObservationPredicate quietCallsUntraced() {
        return (name, context) -> !(context instanceof GrpcServerObservationContext grpcContext
                && QUIET_METHODS.contains(grpcContext.getFullMethodName()));
    }
}
