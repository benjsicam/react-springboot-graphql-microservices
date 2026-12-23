package io.github.benjsicam.blog.gateway.web;

import io.micrometer.context.ThreadLocalAccessor;

import org.slf4j.MDC;

/**
 * Carries the request id (in the logging context) to wherever the request's work runs: Spring GraphQL runs resolvers
 * and data loaders with the thread-local values of the request, through Micrometer's context propagation, which finds
 * this accessor with the ServiceLoader (META-INF/services). The gRPC calls then send it, and their log lines show it.
 */
public class RequestIdAccessor implements ThreadLocalAccessor<String> {

    /** The key of the request id in a Reactor context, as in a GraphQL context. */
    public static final String KEY = RequestIds.MDC_KEY;

    @Override
    public Object key() {
        return KEY;
    }

    @Override
    public String getValue() {
        return MDC.get(RequestIds.MDC_KEY);
    }

    @Override
    public void setValue(String value) {
        MDC.put(RequestIds.MDC_KEY, value);
    }

    @Override
    public void setValue() {
        MDC.remove(RequestIds.MDC_KEY);
    }
}
