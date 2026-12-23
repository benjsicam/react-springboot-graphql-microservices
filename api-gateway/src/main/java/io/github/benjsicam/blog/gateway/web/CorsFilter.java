package io.github.benjsicam.blog.gateway.web;

import java.io.IOException;
import java.util.List;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * CORS for the GraphQL endpoint: a page on one of the allowed origins (CORS_ORIGINS) may call the API with the user's
 * cookies; for any other origin, the response has no CORS headers, so the browser does not share it, and a preflight
 * gets none either, so the browser does not send the request. The web app is served from the gateway's own origin
 * (through its proxy) and needs none of this.
 *
 * <p>The API takes JSON POSTs only, which a browser sends cross-site only after a preflight: a page on an origin that
 * is not allowed cannot make the user's browser send one, so that the API needs no CSRF token.
 */
public class CorsFilter extends OncePerRequestFilter {

    /** The header that GraphQL clients send to pass CSRF prevention, as in the other implementations of the blog. */
    public static final String CSRF_HEADER = "x-graphql-yoga-csrf";

    private static final String ALLOWED_METHODS = "GET, POST";

    private static final String ALLOWED_HEADERS = "content-type, " + CSRF_HEADER;

    private static final String MAX_AGE_SECONDS = "600";

    private final String path;

    private final List<String> allowedOrigins;

    public CorsFilter(String path, List<String> allowedOrigins) {
        this.path = path;
        this.allowedOrigins = List.copyOf(allowedOrigins);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !path.equals(request.getRequestURI());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String origin = request.getHeader(HttpHeaders.ORIGIN);
        // Whether a response may be shared depends on the Origin header: caches must keep one per origin
        response.addHeader(HttpHeaders.VARY, HttpHeaders.ORIGIN);

        boolean allowed = origin != null && allowedOrigins.contains(origin);
        if (allowed) {
            response.setHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, origin);
            response.setHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true");
        }

        boolean preflight = HttpMethod.OPTIONS.matches(request.getMethod())
                && request.getHeader(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD) != null;
        if (!preflight) {
            chain.doFilter(request, response);
            return;
        }
        if (allowed) {
            response.setHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_METHODS, ALLOWED_METHODS);
            response.setHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS, ALLOWED_HEADERS);
            response.setHeader(HttpHeaders.ACCESS_CONTROL_MAX_AGE, MAX_AGE_SECONDS);
        }
        response.setStatus(HttpServletResponse.SC_NO_CONTENT);
    }
}
