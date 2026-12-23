package io.github.benjsicam.blog.grpc;

import io.grpc.Context;
import io.grpc.Metadata;

/**
 * Who a call is made for. The gateway names the signed-in user in the call's {@code user} metadata, for the writes that
 * only a record's author may make; the services trust it, as they are reachable from the gateway only.
 */
public final class Callers {

    public static final Metadata.Key<String> USER_METADATA_KEY =
            Metadata.Key.of("user", Metadata.ASCII_STRING_MARSHALLER);

    static final Context.Key<String> USER_CONTEXT_KEY = Context.key("user");

    private Callers() {
    }

    /** The id of the user the current call is made for, or an empty string when it names none. */
    public static String currentUser() {
        String user = USER_CONTEXT_KEY.get();
        return user == null ? "" : user;
    }

    /** The context of a call made with these headers. */
    public static Context withUser(Context context, Metadata headers) {
        String user = headers.get(USER_METADATA_KEY);
        return user == null ? context : context.withValue(USER_CONTEXT_KEY, user);
    }
}
