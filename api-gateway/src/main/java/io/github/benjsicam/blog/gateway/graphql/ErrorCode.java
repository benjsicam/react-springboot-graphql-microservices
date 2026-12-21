package io.github.benjsicam.blog.gateway.graphql;

import graphql.ErrorClassification;

/** The {@code extensions.code} of the errors that clients see, as in the other implementations of the blog. */
public enum ErrorCode implements ErrorClassification {
    BAD_REQUEST,
    BAD_USER_INPUT,
    CONFLICT,
    FORBIDDEN,
    NOT_FOUND,
    SERVICE_UNAVAILABLE,
    TOO_MANY_REQUESTS,
    UNAUTHENTICATED,
    INTERNAL_SERVER_ERROR
}
