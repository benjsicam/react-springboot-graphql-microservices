package io.github.benjsicam.blog.gateway.graphql;

import java.util.Locale;
import java.util.Map;

import graphql.parser.ParserOptions;
import io.github.benjsicam.blog.gateway.auth.AuthCookies;
import io.github.benjsicam.blog.gateway.auth.Authenticator;
import io.github.benjsicam.blog.gateway.auth.RequestSession;
import io.github.benjsicam.blog.gateway.auth.ResponseCookies;
import io.github.benjsicam.blog.gateway.web.RequestIdAccessor;
import io.github.benjsicam.blog.gateway.web.RequestIdFilter;
import io.github.benjsicam.blog.gateway.web.RequestIds;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.graphql.ResponseError;
import org.springframework.graphql.server.WebGraphQlInterceptor;
import org.springframework.graphql.server.WebGraphQlRequest;
import org.springframework.graphql.server.WebGraphQlResponse;
import org.springframework.graphql.server.WebSocketGraphQlRequest;
import org.springframework.http.HttpCookie;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.util.context.Context;

/**
 * Prepares each GraphQL operation, over HTTP and WebSocket alike: its {@link RequestSession} (its cookies, client
 * address, and the user it is made for), its request id, and the parser's limits (see {@link OperationLimits}). Once
 * it is done, the HTTP response gets the cookies that it set, and the Retry-After of a rate limit; and a log line says
 * how it went.
 */
@Component
public class GraphQlRequestInterceptor implements WebGraphQlInterceptor {

    private static final Logger log = LoggerFactory.getLogger(GraphQlRequestInterceptor.class);

    private final Authenticator authenticator;

    public GraphQlRequestInterceptor(Authenticator authenticator) {
        this.authenticator = authenticator;
    }

    @Override
    public Mono<WebGraphQlResponse> intercept(WebGraphQlRequest request, Chain chain) {
        // Each operation over a WebSocket has an id of its own, for its logs and the calls it makes
        boolean webSocket = request instanceof WebSocketGraphQlRequest;
        String requestId = webSocket ? RequestIds.newId() : (String) request.getAttributes()
                .getOrDefault(RequestIdFilter.REQUEST_ID_ATTRIBUTE, RequestIds.newId());
        String clientAddress = (String) request.getAttributes().get(RequestIdFilter.CLIENT_ADDRESS_ATTRIBUTE);

        ResponseCookies responseCookies = new ResponseCookies();
        RequestSession session = new RequestSession(authenticator,
                cookie(request, AuthCookies.ACCESS_TOKEN_COOKIE), cookie(request, AuthCookies.REFRESH_TOKEN_COOKIE),
                clientAddress, responseCookies);

        // The API answers in English, whatever the client's Accept-Language: graphql-java's own messages too
        request.configureExecutionInput((input, builder) -> builder
                .locale(Locale.ENGLISH)
                .graphQLContext(Map.of(
                        RequestSession.CONTEXT_KEY, session,
                        ParserOptions.class, OperationLimits.PARSER_OPTIONS))
                .build());

        long start = System.nanoTime();
        return chain.next(request)
                .doOnNext(response -> {
                    responseCookies.writeTo(response.getResponseHeaders());
                    Object retryAfter = retryAfterOf(response);
                    if (retryAfter != null) {
                        response.getResponseHeaders().set(HttpHeaders.RETRY_AFTER, retryAfter.toString());
                    }
                    logOperation(request, response, requestId, start);
                })
                .contextWrite(Context.of(RequestIdAccessor.KEY, requestId));
    }

    private static String cookie(WebGraphQlRequest request, String name) {
        HttpCookie cookie = request.getCookies().getFirst(name);
        return cookie == null || cookie.getValue().isEmpty() ? null : cookie.getValue();
    }

    private static Object retryAfterOf(WebGraphQlResponse response) {
        for (ResponseError error : response.getErrors()) {
            if (ErrorCode.TOO_MANY_REQUESTS.name().equals(error.getExtensions().get("code"))) {
                return error.getExtensions().get("retryAfter");
            }
        }
        return null;
    }

    /** One line per operation: its name, whether it failed, and how long it took. */
    private static void logOperation(WebGraphQlRequest request, WebGraphQlResponse response, String requestId,
            long start) {
        long durationMs = (System.nanoTime() - start) / 1_000_000;
        String operation = request.getOperationName() == null ? "anonymous" : request.getOperationName();
        log.atInfo()
                .addKeyValue(RequestIds.MDC_KEY, requestId)
                .addKeyValue("operationName", operation)
                .addKeyValue("errors", response.getErrors().size())
                .addKeyValue("durationMs", durationMs)
                .log("GraphQL operation {} answered with {} errors in {} ms", operation, response.getErrors().size(),
                        durationMs);
    }
}
