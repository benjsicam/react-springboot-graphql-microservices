package io.github.benjsicam.blog.grpc;

import io.grpc.Status;

/**
 * An error that a service answers with a gRPC status and a message of its own, written for the caller. Every other
 * exception is answered with INTERNAL and a message that tells nothing of the service's internals.
 */
public class ServiceException extends RuntimeException {

    private final Status.Code code;

    public ServiceException(Status.Code code, String message) {
        super(message);
        this.code = code;
    }

    public ServiceException(Status.Code code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
    }

    public Status.Code getCode() {
        return code;
    }

    public static ServiceException notFound() {
        return new ServiceException(Status.Code.NOT_FOUND, ErrorMessages.RECORD_NOT_FOUND);
    }

    public static ServiceException invalidArgument(String message) {
        return new ServiceException(Status.Code.INVALID_ARGUMENT, message);
    }

    public static ServiceException permissionDenied() {
        return new ServiceException(Status.Code.PERMISSION_DENIED, ErrorMessages.NOT_ALLOWED);
    }

    public static ServiceException unavailable() {
        return new ServiceException(Status.Code.UNAVAILABLE, ErrorMessages.SERVICE_UNAVAILABLE);
    }
}
