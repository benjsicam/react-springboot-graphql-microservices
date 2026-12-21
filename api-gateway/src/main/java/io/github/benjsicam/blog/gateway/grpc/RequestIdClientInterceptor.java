package io.github.benjsicam.blog.gateway.grpc;

import io.github.benjsicam.blog.gateway.web.RequestIds;
import io.grpc.CallOptions;
import io.grpc.Channel;
import io.grpc.ClientCall;
import io.grpc.ClientInterceptor;
import io.grpc.ForwardingClientCall;
import io.grpc.Metadata;
import io.grpc.MethodDescriptor;

import org.slf4j.MDC;

/** Sends the id of the request being handled in each call's metadata, so that the microservice logs it too. */
public class RequestIdClientInterceptor implements ClientInterceptor {

    static final Metadata.Key<String> REQUEST_ID_METADATA_KEY =
            Metadata.Key.of(RequestIds.HEADER, Metadata.ASCII_STRING_MARSHALLER);

    @Override
    public <Q, R> ClientCall<Q, R> interceptCall(MethodDescriptor<Q, R> method, CallOptions options, Channel next) {
        // Read where the call is made: the call may start on another thread
        String requestId = MDC.get(RequestIds.MDC_KEY);
        return new ForwardingClientCall.SimpleForwardingClientCall<>(next.newCall(method, options)) {
            @Override
            public void start(Listener<R> listener, Metadata headers) {
                if (requestId != null) {
                    headers.put(REQUEST_ID_METADATA_KEY, requestId);
                }
                super.start(listener, headers);
            }
        };
    }
}
