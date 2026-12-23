package io.github.benjsicam.blog.grpc.server;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import io.github.benjsicam.blog.grpc.ErrorMessages;
import io.github.benjsicam.blog.grpc.ServiceException;
import io.grpc.Status;
import io.grpc.StatusException;
import io.grpc.StatusRuntimeException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.grpc.server.exception.GrpcExceptionHandler;

/**
 * Answers every error with a gRPC status instead of UNKNOWN: a {@link ServiceException} with its own status and
 * message, a library's exception as an {@link ExceptionTranslator} says, and anything else with INTERNAL and a message
 * that tells nothing of the service's internals. The caller's mistakes are logged as warnings without a stack; any
 * other error with its stack.
 */
public class ServiceExceptionHandler implements GrpcExceptionHandler {

    /** The statuses of errors that the caller made, rather than the service. */
    static final Set<Status.Code> CLIENT_ERRORS = EnumSet.of(Status.Code.CANCELLED, Status.Code.INVALID_ARGUMENT,
            Status.Code.NOT_FOUND, Status.Code.ALREADY_EXISTS, Status.Code.PERMISSION_DENIED,
            Status.Code.FAILED_PRECONDITION, Status.Code.ABORTED, Status.Code.OUT_OF_RANGE,
            Status.Code.UNAUTHENTICATED);

    private static final Logger log = LoggerFactory.getLogger(ServiceExceptionHandler.class);

    private final List<ExceptionTranslator> translators;

    public ServiceExceptionHandler(List<ExceptionTranslator> translators) {
        this.translators = List.copyOf(translators);
    }

    @Override
    public StatusException handleException(Throwable exception) {
        if (exception instanceof StatusRuntimeException statusException) {
            return statusException.getStatus().asException(statusException.getTrailers());
        }

        ServiceException error = translate(exception);

        if (error == null) {
            log.error("Call failed", exception);
            return Status.INTERNAL.withDescription(ErrorMessages.INTERNAL_ERROR).asException();
        }

        if (CLIENT_ERRORS.contains(error.getCode())) {
            log.warn("Call refused: {} ({})", error.getMessage(), error.getCode());
        } else {
            log.error("Call failed: {}", error.getMessage(), exception);
        }

        return Status.fromCode(error.getCode()).withDescription(error.getMessage()).asException();
    }

    private ServiceException translate(Throwable exception) {
        if (exception instanceof ServiceException serviceException) {
            return serviceException;
        }
        for (ExceptionTranslator translator : translators) {
            ServiceException error = translator.translate(exception);
            if (error != null) {
                return error;
            }
        }
        return null;
    }
}
