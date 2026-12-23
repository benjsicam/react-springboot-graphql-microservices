package io.github.benjsicam.blog.data.testing;

import java.util.concurrent.TimeUnit;

import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.grpc.Metadata;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.AbstractStub;
import io.grpc.stub.MetadataUtils;
import org.junit.jupiter.api.function.Executable;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** A plaintext channel to the service under test, and assertions on the statuses of failed calls. */
public final class GrpcTestClient implements AutoCloseable {

    private final ManagedChannel channel;

    public GrpcTestClient(int port) {
        this.channel = ManagedChannelBuilder.forAddress("localhost", port).usePlaintext().build();
    }

    public ManagedChannel channel() {
        return channel;
    }

    /** The stub, making its calls for this user, as the gateway does for the writes that only an author may make. */
    public static <S extends AbstractStub<S>> S asUser(S stub, String user) {
        Metadata headers = new Metadata();
        headers.put(Metadata.Key.of("user", Metadata.ASCII_STRING_MARSHALLER), user);
        return stub.withInterceptors(MetadataUtils.newAttachHeadersInterceptor(headers));
    }

    /** Asserts that the call fails with this status code, and returns the failure. */
    public static StatusRuntimeException assertStatus(Status.Code code, Executable call) {
        StatusRuntimeException failure = assertThrows(StatusRuntimeException.class, call);
        assertThat(failure.getStatus().getCode()).isEqualTo(code);
        return failure;
    }

    @Override
    public void close() throws InterruptedException {
        channel.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
    }
}
