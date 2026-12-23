package io.github.benjsicam.blog.gateway.config;

import java.net.URI;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The settings of the gateway.
 *
 * @param secureCookies whether the auth cookies are sent over HTTPS only (true in production)
 * @param corsOrigins the origins (scheme, host and port) other than the gateway's own that browsers may call the API
 *     from, with the user's cookies (CORS_ORIGINS); none by default
 * @param trustProxy which proxies to believe about the client's address (TRUST_PROXY): see {@code ClientAddresses}
 * @param passwordResetUrl the web app's page that a password reset link leads to, an http(s) URL (PASSWORD_RESET_URL)
 */
@ConfigurationProperties("blog.gateway")
public record GatewayProperties(
        @DefaultValue("false") boolean secureCookies,
        @DefaultValue List<String> corsOrigins,
        @DefaultValue("") String trustProxy,
        URI passwordResetUrl) {

    public GatewayProperties {
        // The gateway does not start without a page to send password reset links to
        if (passwordResetUrl == null || !passwordResetUrl.isAbsolute()) {
            throw new IllegalArgumentException(
                    "PASSWORD_RESET_URL must be the URL of the page where users choose a new password");
        }
        if (!"http".equals(passwordResetUrl.getScheme()) && !"https".equals(passwordResetUrl.getScheme())) {
            throw new IllegalArgumentException("PASSWORD_RESET_URL must be an http(s) URL");
        }
        // As origins are compared with the Origin header, which has no trailing slash
        corsOrigins = corsOrigins.stream()
                .map(origin -> origin.trim().replaceAll("/+$", ""))
                .filter(origin -> !origin.isEmpty())
                .toList();
    }
}
