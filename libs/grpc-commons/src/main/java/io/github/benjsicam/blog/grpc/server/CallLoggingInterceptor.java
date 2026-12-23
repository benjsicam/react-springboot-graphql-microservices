package io.github.benjsicam.blog.grpc.server;

import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import io.github.benjsicam.blog.grpc.RequestIds;
import io.grpc.ForwardingServerCall;
import io.grpc.ForwardingServerCallListener;
import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.Status;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.slf4j.event.Level;

/**
 * Puts the request id that the caller sent (or a new one) in the logging context of everything that handles a call,
 * and logs one line per call once it is answered: the method, the status and the duration. Requests and responses are
 * never logged, since they hold personal data. Health checks and the search feed's polls, which come every few
 * seconds, are logged at debug level only.
 */
public class CallLoggingInterceptor implements ServerInterceptor {

    private static final Logger log = LoggerFactory.getLogger(CallLoggingInterceptor.class);

    private final Set<String> quietMethods;

    public CallLoggingInterceptor(Set<String> quietMethods) {
        this.quietMethods = Set.copyOf(quietMethods);
    }

    @Override
    public <Q, R> ServerCall.Listener<Q> interceptCall(ServerCall<Q, R> call, Metadata headers,
            ServerCallHandler<Q, R> next) {
        String requestId = RequestIds.usable(headers.get(RequestIds.METADATA_KEY));
        String method = call.getMethodDescriptor().getFullMethodName();
        Level level = quietMethods.contains(method) ? Level.DEBUG : Level.INFO;
        long start = System.nanoTime();

        ServerCall<Q, R> loggedCall = new ForwardingServerCall.SimpleForwardingServerCall<>(call) {
            @Override
            public void close(Status status, Metadata trailers) {
                withRequestId(requestId, () -> {
                    long durationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
                    log.atLevel(level)
                            .addKeyValue("method", method)
                            .addKeyValue("status", status.getCode().name())
                            .addKeyValue("durationMs", durationMs)
                            .log("gRPC call {} answered {} in {} ms", method, status.getCode(), durationMs);
                    return null;
                });
                super.close(status, trailers);
            }
        };

        ServerCall.Listener<Q> listener = withRequestId(requestId, () -> next.startCall(loggedCall, headers));

        // Each event of the call may run on another thread: each one gets the request id in its logging context
        return new ForwardingServerCallListener.SimpleForwardingServerCallListener<>(listener) {
            @Override
            public void onMessage(Q message) {
                withRequestId(requestId, () -> {
                    super.onMessage(message);
                    return null;
                });
            }

            @Override
            public void onHalfClose() {
                withRequestId(requestId, () -> {
                    super.onHalfClose();
                    return null;
                });
            }

            @Override
            public void onCancel() {
                withRequestId(requestId, () -> {
                    super.onCancel();
                    return null;
                });
            }

            @Override
            public void onComplete() {
                withRequestId(requestId, () -> {
                    super.onComplete();
                    return null;
                });
            }

            @Override
            public void onReady() {
                withRequestId(requestId, () -> {
                    super.onReady();
                    return null;
                });
            }
        };
    }

    private static <T> T withRequestId(String requestId, Supplier<T> action) {
        String previous = MDC.get(RequestIds.MDC_KEY);
        MDC.put(RequestIds.MDC_KEY, requestId);
        try {
            return action.get();
        } finally {
            if (previous == null) {
                MDC.remove(RequestIds.MDC_KEY);
            } else {
                MDC.put(RequestIds.MDC_KEY, previous);
            }
        }
    }
}
