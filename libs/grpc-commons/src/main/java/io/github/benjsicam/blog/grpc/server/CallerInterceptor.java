package io.github.benjsicam.blog.grpc.server;

import io.github.benjsicam.blog.grpc.Callers;
import io.grpc.Context;
import io.grpc.Contexts;
import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;

/** Makes the user a call is made for available to the service, through {@link Callers#currentUser()}. */
public class CallerInterceptor implements ServerInterceptor {

    @Override
    public <Q, R> ServerCall.Listener<Q> interceptCall(ServerCall<Q, R> call, Metadata headers,
            ServerCallHandler<Q, R> next) {
        return Contexts.interceptCall(Callers.withUser(Context.current(), headers), call, headers, next);
    }
}
