package io.github.benjsicam.blog.gateway.query;

/** The payload of the delete mutations: how many records were deleted. */
public record DeletePayload(int count) {
}
