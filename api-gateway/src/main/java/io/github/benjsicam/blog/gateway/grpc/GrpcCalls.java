package io.github.benjsicam.blog.gateway.grpc;

import java.util.Optional;
import java.util.function.Supplier;

import io.github.benjsicam.blog.gateway.graphql.ApiException;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;

/** Ways to take the answers of the microservices. */
public final class GrpcCalls {

    private GrpcCalls() {
    }

    /**
     * For a call whose record may not exist: the record, or nothing for the microservice's NOT_FOUND. Any other error
     * (the microservice is down, times out, fails) goes through, to be logged and answered as an unexpected error.
     */
    public static <T> Optional<T> ifFound(Supplier<T> call) {
        try {
            return Optional.of(call.get());
        } catch (StatusRuntimeException e) {
            if (hasCode(e, Status.Code.NOT_FOUND)) {
                return Optional.empty();
            }
            throw e;
        }
    }

    /**
     * For a write that a unique field may refuse (ALREADY_EXISTS, from the database's unique index): that refusal
     * becomes {@code replacement}. The check before the write answers most requests; this answers the ones that raced
     * it.
     */
    public static <T> T unlessAlreadyExists(Supplier<T> call, ApiException replacement) {
        try {
            return call.get();
        } catch (StatusRuntimeException e) {
            if (hasCode(e, Status.Code.ALREADY_EXISTS)) {
                throw replacement;
            }
            throw e;
        }
    }

    public static boolean hasCode(Throwable error, Status.Code code) {
        return error instanceof StatusRuntimeException grpc && grpc.getStatus().getCode() == code;
    }
}
