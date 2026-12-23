package io.github.benjsicam.blog.gateway.auth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import io.github.benjsicam.blog.gateway.config.JwtProperties;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TokensTests {

    private static final JwtProperties PROPERTIES = new JwtProperties(
            "an-access-token-secret-of-at-least-32-bytes", "a-refresh-token-secret-of-at-least-32-bytes",
            "application", "public");

    private final MutableClock clock = new MutableClock(Instant.parse("2026-12-21T00:00:00Z"));

    private final Tokens tokens = new Tokens(PROPERTIES, clock);

    @Test
    void anAccessTokenCarriesItsUserAndVersionUntilItExpires() {
        String token = tokens.accessToken("user-1", 3);

        assertThat(tokens.readAccessToken(token)).hasValue(new Tokens.AccessClaims("user-1", 3));

        clock.advance(Tokens.ACCESS_TOKEN_TTL.plusSeconds(1));
        assertThat(tokens.readAccessToken(token)).isEmpty();
    }

    @Test
    void aRefreshTokenNamesItsSessionAndItself() {
        Tokens.RefreshToken refresh = tokens.refreshToken("user-1", "session-1", 2);

        assertThat(refresh.expiresAt()).isEqualTo(clock.instant().plus(Tokens.REFRESH_TOKEN_TTL));
        assertThat(tokens.readRefreshToken(refresh.token()))
                .hasValue(new Tokens.RefreshClaims("user-1", "session-1", refresh.tokenId(), 2));

        clock.advance(Tokens.REFRESH_TOKEN_TTL.plusSeconds(1));
        assertThat(tokens.readRefreshToken(refresh.token())).isEmpty();
    }

    @Test
    void aTokenOfTheOtherKindOrAnotherAudienceIsRefused() {
        String access = tokens.accessToken("user-1", 0);
        String refresh = tokens.refreshToken("user-1", "session-1", 0).token();
        Tokens otherAudience = new Tokens(new JwtProperties(PROPERTIES.accessTokenSecret(),
                PROPERTIES.refreshTokenSecret(), "application", "admin"), clock);

        assertThat(tokens.readRefreshToken(access)).isEmpty();
        assertThat(tokens.readAccessToken(refresh)).isEmpty();
        assertThat(otherAudience.readAccessToken(access)).isEmpty();
        assertThat(tokens.readAccessToken(access + "x")).isEmpty();
        assertThat(tokens.readAccessToken("")).isEmpty();
    }

    /** A clock that a test moves forward. */
    private static final class MutableClock extends Clock {

        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
