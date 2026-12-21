package io.github.benjsicam.blog.data.cache;

import io.github.benjsicam.blog.grpc.ErrorMessages;
import io.github.benjsicam.blog.grpc.ServiceException;
import io.grpc.Status;

/**
 * A write that must uncache the records it changes, and cannot because the cache cannot be reached. The write did not
 * happen, and can be retried: UNAVAILABLE.
 */
public class CacheUnavailableException extends ServiceException {

    public CacheUnavailableException(Throwable cause) {
        super(Status.Code.UNAVAILABLE, ErrorMessages.SERVICE_UNAVAILABLE, cause);
    }
}
