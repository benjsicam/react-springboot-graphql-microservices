package io.github.benjsicam.blog.gateway.config;

import java.nio.charset.StandardCharsets;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The secrets and claims of the access and refresh tokens (JWT_ACCESSTOKEN_SECRET, JWT_REFRESHTOKEN_SECRET,
 * JWT_ISSUER and JWT_AUDIENCE). Tokens are signed with HMAC-SHA256, which takes a secret of 32 bytes at least.
 */
@ConfigurationProperties("blog.jwt")
public record JwtProperties(String accessTokenSecret, String refreshTokenSecret, String issuer, String audience) {

    private static final int MIN_SECRET_BYTES = 32;

    public JwtProperties {
        requireSecret("JWT_ACCESSTOKEN_SECRET", accessTokenSecret);
        requireSecret("JWT_REFRESHTOKEN_SECRET", refreshTokenSecret);
        if (issuer == null || issuer.isBlank() || audience == null || audience.isBlank()) {
            throw new IllegalArgumentException("JWT_ISSUER and JWT_AUDIENCE must be set");
        }
    }

    private static void requireSecret(String name, String secret) {
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < MIN_SECRET_BYTES) {
            throw new IllegalArgumentException(name + " must be set, to " + MIN_SECRET_BYTES + " bytes or more");
        }
    }
}
