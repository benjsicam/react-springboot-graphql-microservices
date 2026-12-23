package io.github.benjsicam.blog.gateway.auth;

/** The tokens of a session: a short-lived access token, and the refresh token that gets the next ones. */
public record SessionTokens(String accessToken, String refreshToken) {
}
