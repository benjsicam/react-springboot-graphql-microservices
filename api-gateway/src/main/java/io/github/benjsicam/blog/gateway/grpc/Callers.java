package io.github.benjsicam.blog.gateway.grpc;

import io.grpc.Metadata;
import io.grpc.stub.AbstractStub;
import io.grpc.stub.MetadataUtils;

/**
 * Names the signed-in user in a call's {@code user} metadata, for the writes that only a record's author may make: the
 * microservices check it against the record's author.
 */
public final class Callers {

    public static final Metadata.Key<String> USER_METADATA_KEY =
            Metadata.Key.of("user", Metadata.ASCII_STRING_MARSHALLER);

    private Callers() {
    }

    /** The stub, for calls made on behalf of this user. */
    public static <S extends AbstractStub<S>> S asUser(S stub, String userId) {
        Metadata metadata = new Metadata();
        metadata.put(USER_METADATA_KEY, userId);
        return stub.withInterceptors(MetadataUtils.newAttachHeadersInterceptor(metadata));
    }
}
