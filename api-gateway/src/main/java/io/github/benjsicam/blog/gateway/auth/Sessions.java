package io.github.benjsicam.blog.gateway.auth;

import java.time.Clock;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

import io.github.benjsicam.blog.proto.user.User;

import org.springframework.stereotype.Component;

/**
 * Starts, refreshes, ends and revokes the sessions of the accounts: their tokens (see {@link Tokens}), their state in
 * Redis (see {@link RefreshSessions}) and the accounts' token versions (see {@link TokenVersions}).
 */
@Component
public class Sessions {

    private final Tokens tokens;

    private final RefreshSessions refreshSessions;

    private final TokenVersions tokenVersions;

    private final Clock clock;

    public Sessions(Tokens tokens, RefreshSessions refreshSessions, TokenVersions tokenVersions, Clock clock) {
        this.tokens = tokens;
        this.refreshSessions = refreshSessions;
        this.tokenVersions = tokenVersions;
        this.clock = clock;
    }

    /** The account's current token version, which {@link #start} can start a session under. */
    public long tokenVersion(String userId) {
        return tokenVersions.current(userId);
    }

    /** Whether a token's version is still the account's. */
    public boolean isCurrentVersion(String userId, long version) {
        return version == tokenVersions.current(userId);
    }

    /**
     * Starts a session, at login, and returns its tokens: under {@code version}, the account's token version read
     * before its password was checked, so that a password reset that changes the password meanwhile, and then revokes,
     * revokes this session too.
     */
    public SessionTokens start(User user, long version) {
        String session = UUID.randomUUID().toString();
        Tokens.RefreshToken refreshToken = tokens.refreshToken(user.getId(), session, version);
        refreshSessions.start(session, refreshToken.tokenId(), timeLeft(refreshToken));
        return new SessionTokens(tokens.accessToken(user.getId(), version), refreshToken.token());
    }

    /**
     * Revokes every session of the account, and its access tokens, and starts a new session for the caller, so that a
     * change of email or password signs out every other device (and anyone holding a stolen token) but not the one
     * that made it.
     */
    public SessionTokens revokeAllButNew(User user) {
        return start(user, tokenVersions.revokeAll(user.getId()));
    }

    /** Revokes every session of the account, and its access tokens, as after a password reset: no one stays signed in. */
    public void revokeAll(String userId) {
        tokenVersions.revokeAll(userId);
    }

    /**
     * Replaces the refresh token presented with a new one. Nothing, and the session is revoked, if the token presented
     * had already been replaced: refresh tokens are single use.
     */
    public Optional<SessionTokens> rotate(RefreshSession session) {
        String userId = session.user().getId();
        // Under the version the token was checked against, so that a revocation in between still revokes the new token
        Tokens.RefreshToken next = tokens.refreshToken(userId, session.session(), session.version());
        if (!refreshSessions.rotate(session.session(), session.tokenId(), next.tokenId(), timeLeft(next))) {
            return Optional.empty();
        }
        return Optional.of(new SessionTokens(tokens.accessToken(userId, session.version()), next.token()));
    }

    /** Revokes the session of a refresh token, at logout. An invalid or expired token has nothing left to revoke. */
    public void end(String refreshToken) {
        tokens.readRefreshToken(refreshToken).ifPresent(claims -> refreshSessions.revoke(claims.session()));
    }

    /** The session lives as long as its latest token. */
    private Duration timeLeft(Tokens.RefreshToken token) {
        return Duration.between(clock.instant(), token.expiresAt());
    }
}
