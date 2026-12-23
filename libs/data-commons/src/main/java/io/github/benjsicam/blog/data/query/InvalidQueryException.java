package io.github.benjsicam.blog.data.query;

import io.github.benjsicam.blog.grpc.ServiceException;
import io.grpc.Status;

/** A query that the caller got wrong: answered with INVALID_ARGUMENT. */
public class InvalidQueryException extends ServiceException {

    public InvalidQueryException(String message) {
        super(Status.Code.INVALID_ARGUMENT, message);
    }
}
