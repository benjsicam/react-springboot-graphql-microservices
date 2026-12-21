package io.github.benjsicam.blog.gateway.graphql;

import org.springframework.graphql.server.WebGraphQlHandler;
import org.springframework.graphql.server.WebGraphQlResponse;
import org.springframework.graphql.server.webmvc.GraphQlHttpHandler;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.function.ServerRequest;

/**
 * The GraphQL endpoint over HTTP, which answers an operation over a rate limit with 429 Too Many Requests (and
 * Retry-After, see GraphQlRequestInterceptor), as the other implementations of the blog do. Spring GraphQL picks the
 * status in {@link #selectResponseStatus}, which only a subclass can change: its constructors are deprecated in favor
 * of a builder, which has no way to change it yet.
 */
@SuppressWarnings("removal")
public class RateLimitedStatusHttpHandler extends GraphQlHttpHandler {

    public RateLimitedStatusHttpHandler(WebGraphQlHandler webGraphQlHandler) {
        super(webGraphQlHandler);
    }

    @Override
    protected HttpStatus selectResponseStatus(ServerRequest request, WebGraphQlResponse response, MediaType mediaType) {
        boolean limited = response.getErrors().stream()
                .anyMatch(error -> ErrorCode.TOO_MANY_REQUESTS.name().equals(error.getExtensions().get("code")));
        return limited ? HttpStatus.TOO_MANY_REQUESTS : super.selectResponseStatus(request, response, mediaType);
    }
}
