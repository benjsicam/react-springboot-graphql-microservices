package io.github.benjsicam.blog.gateway.auth;

import java.util.Optional;

import io.github.benjsicam.blog.gateway.graphql.ApiException;
import io.github.benjsicam.blog.proto.user.User;

/**
 * Who makes a GraphQL operation, and what it sends and gets back besides the operation: its auth cookies, its client
 * address and the cookies to set. It is in the operation's GraphQL context, under {@link #CONTEXT_KEY}. The user is
 * found once, when a resolver first asks:
 * <ul>
 * <li>{@link #requireUser()} for the operations that need a signed-in user;</li>
 * <li>{@link #optionalUser()} for those that anyone may run, and that show the signed-in user more (such as their own
 * drafts). A token that is there but no longer valid fails as with requireUser (UNAUTHENTICATED), so that the client
 * refreshes its session rather than be shown less than it should;</li>
 * <li>{@link #knownViewer()} for the fields of the records, which show more to the user that the operation found, if
 * any, without looking for one.</li>
 * </ul>
 */
public final class RequestSession {

    public static final String CONTEXT_KEY = "requestSession";

    private final Authenticator authenticator;

    private final String accessToken;

    private final String refreshToken;

    private final String clientAddress;

    private final ResponseCookies responseCookies;

    private boolean authenticated;

    private User viewer;

    public RequestSession(Authenticator authenticator, String accessToken, String refreshToken, String clientAddress,
            ResponseCookies responseCookies) {
        this.authenticator = authenticator;
        this.accessToken = accessToken;
        this.refreshToken = refreshToken;
        this.clientAddress = clientAddress;
        this.responseCookies = responseCookies;
    }

    /** The signed-in user. */
    public synchronized User requireUser() {
        authenticate();
        if (viewer == null) {
            throw ApiException.unauthenticated();
        }
        return viewer;
    }

    /** The signed-in user, if the request has an access token; with one that is not valid, it fails. */
    public synchronized Optional<User> optionalUser() {
        if (viewer != null) {
            return Optional.of(viewer);
        }
        if (accessToken == null) {
            return Optional.empty();
        }
        return Optional.of(requireUser());
    }

    /** The session of the refresh token, which refreshToken trades for new tokens. */
    public synchronized RefreshSession requireRefreshSession() {
        RefreshSession session = authenticator.refreshSessionOf(refreshToken)
                .orElseThrow(ApiException::unauthenticated);
        signedIn(session.user());
        return session;
    }

    /** The user that the operation has found, if any. */
    public synchronized Optional<User> knownViewer() {
        return Optional.ofNullable(viewer);
    }

    /** The id of the user that the operation has found, if any. */
    public Optional<String> knownViewerId() {
        return knownViewer().map(User::getId);
    }

    /** Makes a user the viewer, once signed up or signed in: the payload then shows them their own email. */
    public synchronized void signedIn(User user) {
        authenticated = true;
        viewer = user;
    }

    public String refreshToken() {
        return refreshToken;
    }

    /** The client's address, which the rate limits count against. */
    public String clientAddress() {
        return clientAddress;
    }

    public ResponseCookies responseCookies() {
        return responseCookies;
    }

    private void authenticate() {
        if (!authenticated) {
            viewer = accessToken == null ? null : authenticator.userOf(accessToken).orElse(null);
            authenticated = true;
        }
    }
}
