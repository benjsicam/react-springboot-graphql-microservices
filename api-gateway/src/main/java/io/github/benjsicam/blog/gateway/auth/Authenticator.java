package io.github.benjsicam.blog.gateway.auth;

import java.util.Optional;

import io.github.benjsicam.blog.proto.commons.Id;
import io.github.benjsicam.blog.proto.user.User;
import io.github.benjsicam.blog.proto.user.UsersServiceGrpc.UsersServiceBlockingStub;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;

import org.springframework.stereotype.Component;

/**
 * Finds who a token belongs to. A token that is invalid or expired, of a revoked version (see {@link TokenVersions}),
 * or of an account that no longer exists, belongs to no one.
 */
@Component
public class Authenticator {

    private final Tokens tokens;

    private final Sessions sessions;

    private final UsersServiceBlockingStub usersService;

    public Authenticator(Tokens tokens, Sessions sessions, UsersServiceBlockingStub usersService) {
        this.tokens = tokens;
        this.sessions = sessions;
        this.usersService = usersService;
    }

    /** The account of an access token. */
    public Optional<User> userOf(String accessToken) {
        Optional<Tokens.AccessClaims> claims = tokens.readAccessToken(accessToken);
        if (claims.isEmpty() || !sessions.isCurrentVersion(claims.get().userId(), claims.get().version())) {
            return Optional.empty();
        }
        return findUser(claims.get().userId());
    }

    /**
     * The session of a refresh token. Whether the token is still its session's current one is checked when it is used
     * (see {@link Sessions#rotate}).
     */
    public Optional<RefreshSession> refreshSessionOf(String refreshToken) {
        Optional<Tokens.RefreshClaims> claims = tokens.readRefreshToken(refreshToken);
        if (claims.isEmpty() || !sessions.isCurrentVersion(claims.get().userId(), claims.get().version())) {
            return Optional.empty();
        }
        Tokens.RefreshClaims refresh = claims.get();
        return findUser(refresh.userId())
                .map(user -> new RefreshSession(user, refresh.session(), refresh.tokenId(), refresh.version()));
    }

    private Optional<User> findUser(String id) {
        try {
            return Optional.of(usersService.findUnique(Id.newBuilder().setId(id).build()));
        } catch (StatusRuntimeException e) {
            if (e.getStatus().getCode() == Status.Code.NOT_FOUND) {
                return Optional.empty();
            }
            throw e;
        }
    }
}
