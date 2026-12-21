package io.github.benjsicam.blog.gateway.auth;

import java.time.Duration;

import io.github.benjsicam.blog.gateway.config.GatewayProperties;

import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

/**
 * The cookies that carry the tokens: HTTP only, so that scripts cannot read them; SameSite=Strict, so that browsers
 * never send them with a request from another site; and Secure in production, so that they only travel over HTTPS. Each
 * lasts as long as its token.
 */
@Component
public class AuthCookies {

    public static final String ACCESS_TOKEN_COOKIE = "access-token";

    public static final String REFRESH_TOKEN_COOKIE = "refresh-token";

    private static final String PATH = "/";

    private final boolean secure;

    public AuthCookies(GatewayProperties properties) {
        this.secure = properties.secureCookies();
    }

    public void set(ResponseCookies cookies, SessionTokens tokens) {
        cookies.add(cookie(ACCESS_TOKEN_COOKIE, tokens.accessToken(), Tokens.ACCESS_TOKEN_TTL));
        cookies.add(cookie(REFRESH_TOKEN_COOKIE, tokens.refreshToken(), Tokens.REFRESH_TOKEN_TTL));
    }

    public void clear(ResponseCookies cookies) {
        cookies.add(cookie(ACCESS_TOKEN_COOKIE, "", Duration.ZERO));
        cookies.add(cookie(REFRESH_TOKEN_COOKIE, "", Duration.ZERO));
    }

    private ResponseCookie cookie(String name, String value, Duration maxAge) {
        return ResponseCookie.from(name, value)
                .httpOnly(true)
                .path(PATH)
                .sameSite("Strict")
                .secure(secure)
                .maxAge(maxAge)
                .build();
    }
}
