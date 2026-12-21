package io.github.benjsicam.blog.gateway.web;

import java.io.IOException;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.MDC;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Gives every request its id, in the response's X-Request-Id header (for a client to quote when it reports a problem)
 * and in the logging context, and works out the client's address (see {@link ClientAddresses}). Both are request
 * attributes, which the GraphQL layer reads.
 */
public class RequestIdFilter extends OncePerRequestFilter {

    public static final String REQUEST_ID_ATTRIBUTE = RequestIdFilter.class.getName() + ".requestId";

    public static final String CLIENT_ADDRESS_ATTRIBUTE = RequestIdFilter.class.getName() + ".clientAddress";

    private static final String FORWARDED_FOR = "X-Forwarded-For";

    private final ClientAddresses clientAddresses;

    public RequestIdFilter(ClientAddresses clientAddresses) {
        this.clientAddresses = clientAddresses;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String requestId = RequestIds.usable(request.getHeader(RequestIds.HEADER));
        String clientAddress = clientAddresses.clientAddress(request.getRemoteAddr(), request.getHeader(FORWARDED_FOR));

        request.setAttribute(REQUEST_ID_ATTRIBUTE, requestId);
        request.setAttribute(CLIENT_ADDRESS_ATTRIBUTE, clientAddress);
        response.setHeader(RequestIds.HEADER, requestId);

        MDC.put(RequestIds.MDC_KEY, requestId);
        try {
            chain.doFilter(request, response);
        } finally {
            MDC.remove(RequestIds.MDC_KEY);
        }
    }
}
