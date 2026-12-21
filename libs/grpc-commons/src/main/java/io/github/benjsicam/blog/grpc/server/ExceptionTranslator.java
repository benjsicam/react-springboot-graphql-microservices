package io.github.benjsicam.blog.grpc.server;

import io.github.benjsicam.blog.grpc.ServiceException;

/**
 * Turns an exception that a library throws (a database's, a cache's, a search cluster's) into the status the caller
 * gets. Each module that knows such exceptions declares a bean; {@link ServiceExceptionHandler} asks them in order.
 */
@FunctionalInterface
public interface ExceptionTranslator {

    /** The error the caller gets for this exception, or null when this translator does not know it. */
    ServiceException translate(Throwable exception);
}
