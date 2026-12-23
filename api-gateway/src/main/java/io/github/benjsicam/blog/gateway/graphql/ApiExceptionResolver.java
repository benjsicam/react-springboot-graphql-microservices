package io.github.benjsicam.blog.gateway.graphql;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;

import graphql.GraphQLError;
import graphql.GraphqlErrorBuilder;
import graphql.schema.DataFetchingEnvironment;
import io.github.benjsicam.blog.gateway.web.RequestIds;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.graphql.execution.DataFetcherExceptionResolverAdapter;

/**
 * Decides what clients see of an error. An {@link ApiException} is shown as it is, and so is a microservice's answer
 * to a client's mistake (an invalid where or cursor, a record that does not exist, another user's record, a
 * duplicate...), whose message is meant for the client. Anything else is replaced with "Unexpected error." and the
 * request's id, so that internal details (gRPC, Redis, stack traces) do not reach clients but can be found in the
 * logs, where the error is logged here with its stack.
 */
public final class ApiExceptionResolver extends DataFetcherExceptionResolverAdapter {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionResolver.class);

    /** The gRPC statuses that the microservices answer for a client's mistake, with a message meant for the client. */
    private static final Map<Status.Code, ErrorCode> GRPC_CODES = Map.of(
            Status.Code.INVALID_ARGUMENT, ErrorCode.BAD_USER_INPUT,
            Status.Code.NOT_FOUND, ErrorCode.NOT_FOUND,
            Status.Code.PERMISSION_DENIED, ErrorCode.FORBIDDEN,
            Status.Code.ALREADY_EXISTS, ErrorCode.CONFLICT,
            Status.Code.FAILED_PRECONDITION, ErrorCode.BAD_USER_INPUT,
            Status.Code.ABORTED, ErrorCode.CONFLICT);

    public ApiExceptionResolver() {
        // The request id is read from the logging context of the resolver that failed
        setThreadLocalContextAware(true);
    }

    @Override
    protected GraphQLError resolveToSingleError(Throwable exception, DataFetchingEnvironment environment) {
        Throwable error = unwrap(exception);

        if (error instanceof ApiException api) {
            Map<String, Object> extensions = new HashMap<>(api.extensions());
            extensions.put("code", api.code().name());
            return GraphqlErrorBuilder.newError(environment)
                    .message(api.getMessage())
                    .errorType(api.code())
                    .extensions(extensions)
                    .build();
        }

        if (error instanceof StatusRuntimeException grpc) {
            ErrorCode code = GRPC_CODES.get(grpc.getStatus().getCode());
            String details = grpc.getStatus().getDescription();
            if (code != null && details != null && !details.isEmpty()) {
                return GraphqlErrorBuilder.newError(environment)
                        .message(details)
                        .errorType(code)
                        .extensions(Map.of("code", code.name()))
                        .build();
            }
        }

        log.atError()
                .addKeyValue("graphqlPath", environment.getExecutionStepInfo().getPath().toString())
                .setCause(error)
                .log("GraphQL operation failed");

        Map<String, Object> extensions = new HashMap<>();
        extensions.put("code", ErrorCode.INTERNAL_SERVER_ERROR.name());
        String requestId = MDC.get(RequestIds.MDC_KEY);
        if (requestId != null) {
            extensions.put("requestId", requestId);
        }
        return GraphqlErrorBuilder.newError(environment)
                .message(ErrorMessages.UNEXPECTED)
                .errorType(ErrorCode.INTERNAL_SERVER_ERROR)
                .extensions(extensions)
                .build();
    }

    /** The error itself, out of the wrappers of an asynchronous result (a data loader's, for one). */
    static Throwable unwrap(Throwable exception) {
        Throwable error = exception;
        while ((error instanceof CompletionException || error instanceof ExecutionException)
                && error.getCause() != null) {
            error = error.getCause();
        }
        return error;
    }
}
