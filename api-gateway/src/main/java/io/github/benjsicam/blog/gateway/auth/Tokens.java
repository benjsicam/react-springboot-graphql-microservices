package io.github.benjsicam.blog.gateway.auth;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import io.github.benjsicam.blog.gateway.config.JwtProperties;

import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Component;

/**
 * Signs and reads the access and refresh tokens: JWTs signed with HMAC-SHA256, each kind with its own secret, with the
 * gateway's issuer and audience. An access token names its account (the subject, and the {@code user} claim) and the
 * account's token version (the {@code ver} claim); a refresh token also names its session ({@code fam}) and itself
 * ({@code jti}). Neither carries the email or any other personal data.
 */
@Component
public class Tokens {

    /** How long an access token lasts, and its cookie with it. */
    public static final Duration ACCESS_TOKEN_TTL = Duration.ofMinutes(30);

    /**
     * How long a refresh token lasts, and its cookie with it: two days, so that a session survives two days without a
     * visit, each refresh starting the two days again, while an access token stays short-lived.
     */
    public static final Duration REFRESH_TOKEN_TTL = Duration.ofHours(48);

    private static final String USER_CLAIM = "user";

    private static final String VERSION_CLAIM = "ver";

    private static final String SESSION_CLAIM = "fam";

    /** What a valid access token says: its account, and the token version it was issued under. */
    public record AccessClaims(String userId, long version) {
    }

    /** What a valid refresh token says. */
    public record RefreshClaims(String userId, String session, String tokenId, long version) {
    }

    /** A refresh token, its id, and when it expires. */
    public record RefreshToken(String token, String tokenId, Instant expiresAt) {
    }

    private final Signer access;

    private final Signer refresh;

    private final String issuer;

    private final String audience;

    private final Clock clock;

    public Tokens(JwtProperties properties, Clock clock) {
        this.issuer = properties.issuer();
        this.audience = properties.audience();
        this.clock = clock;
        this.access = new Signer(properties.accessTokenSecret(), properties.issuer(), properties.audience(), clock);
        this.refresh = new Signer(properties.refreshTokenSecret(), properties.issuer(), properties.audience(), clock);
    }

    public String accessToken(String userId, long version) {
        Instant now = clock.instant();
        JwtClaimsSet claims = claims(userId, now, ACCESS_TOKEN_TTL)
                .claim(USER_CLAIM, userId)
                .claim(VERSION_CLAIM, version)
                .build();
        return access.sign(claims);
    }

    public RefreshToken refreshToken(String userId, String session, long version) {
        Instant now = clock.instant();
        String tokenId = UUID.randomUUID().toString();
        JwtClaimsSet claims = claims(userId, now, REFRESH_TOKEN_TTL)
                .id(tokenId)
                .claim(SESSION_CLAIM, session)
                .claim(VERSION_CLAIM, version)
                .build();
        return new RefreshToken(refresh.sign(claims), tokenId, now.plus(REFRESH_TOKEN_TTL));
    }

    /** The claims of an access token, if it is valid: well signed, of this issuer and audience, and not expired. */
    public Optional<AccessClaims> readAccessToken(String token) {
        return access.read(token).map(jwt -> new AccessClaims(jwt.getSubject(), versionOf(jwt)));
    }

    /** The claims of a refresh token, if it is valid and names its session and itself. */
    public Optional<RefreshClaims> readRefreshToken(String token) {
        return refresh.read(token)
                .filter(jwt -> jwt.getId() != null && jwt.getClaimAsString(SESSION_CLAIM) != null)
                .map(jwt -> new RefreshClaims(jwt.getSubject(), jwt.getClaimAsString(SESSION_CLAIM), jwt.getId(),
                        versionOf(jwt)));
    }

    private JwtClaimsSet.Builder claims(String userId, Instant now, Duration ttl) {
        return JwtClaimsSet.builder()
                .subject(userId)
                .issuer(issuer)
                .audience(List.of(audience))
                .issuedAt(now)
                .expiresAt(now.plus(ttl));
    }

    /** The token version a token was issued under: tokens without one are version 0. */
    private static long versionOf(Jwt jwt) {
        Object version = jwt.getClaim(VERSION_CLAIM);
        return version instanceof Number number ? number.longValue() : 0;
    }

    /** Signs and reads the tokens of one secret. */
    private static final class Signer {

        private final NimbusJwtEncoder encoder;

        private final NimbusJwtDecoder decoder;

        Signer(String secret, String issuer, String audience, Clock clock) {
            SecretKey key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
            this.encoder = NimbusJwtEncoder.withSecretKey(key).algorithm(MacAlgorithm.HS256).build();
            this.decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
            // Expired by the clock that issued it, with no leeway
            JwtTimestampValidator timestamps = new JwtTimestampValidator(Duration.ZERO);
            timestamps.setClock(clock);
            this.decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                    timestamps,
                    new JwtIssuerValidator(issuer),
                    new JwtClaimValidator<List<String>>(JwtClaimNames.AUD,
                            audiences -> audiences != null && audiences.contains(audience))));
        }

        String sign(JwtClaimsSet claims) {
            JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).type("JWT").build();
            return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        }

        Optional<Jwt> read(String token) {
            if (token == null || token.isEmpty()) {
                return Optional.empty();
            }
            try {
                return Optional.of(decoder.decode(token));
            } catch (JwtException e) {
                return Optional.empty();
            }
        }
    }
}
