package io.github.benjsicam.blog.gateway.web;

import java.io.IOException;
import java.net.URI;
import java.util.List;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Refuses a WebSocket handshake from a page on an origin that may not use the API. Browsers send cookies with a
 * handshake, but no CORS preflight: without this check, any site could open a subscription as its visitor. The
 * gateway's own pages, and the allowed origins (CORS_ORIGINS), may; so may clients that send no Origin header, which
 * are not browser pages.
 */
public class WebSocketOriginFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(WebSocketOriginFilter.class);

    private final List<String> allowedOrigins;

    public WebSocketOriginFilter(List<String> allowedOrigins) {
        this.allowedOrigins = List.copyOf(allowedOrigins);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !"websocket".equalsIgnoreCase(request.getHeader(HttpHeaders.UPGRADE));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String origin = request.getHeader(HttpHeaders.ORIGIN);
        if (isAllowed(origin, request.getHeader(HttpHeaders.HOST))) {
            chain.doFilter(request, response);
            return;
        }
        log.warn("WebSocket handshake refused from origin {}", origin);
        response.sendError(HttpServletResponse.SC_FORBIDDEN);
    }

    boolean isAllowed(String origin, String host) {
        if (origin == null || allowedOrigins.contains(origin)) {
            return true;
        }
        try {
            URI uri = URI.create(origin);
            String originHost = uri.getPort() == -1 ? uri.getHost() : uri.getHost() + ":" + uri.getPort();
            return originHost != null && originHost.equalsIgnoreCase(host);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
