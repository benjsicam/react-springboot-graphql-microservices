package io.github.benjsicam.blog.gateway.auth;

import java.util.ArrayList;
import java.util.List;

import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;

/**
 * The cookies that an operation sets, which its HTTP response carries once the operation is done (see
 * GraphQlRequestInterceptor). Over WebSocket there is no response to carry them: no operation that sets cookies runs
 * there.
 */
public final class ResponseCookies {

    private final List<ResponseCookie> cookies = new ArrayList<>();

    public synchronized void add(ResponseCookie cookie) {
        // The last value of a cookie wins, as each operation of a request may set it
        cookies.removeIf(existing -> existing.getName().equals(cookie.getName()));
        cookies.add(cookie);
    }

    public synchronized void writeTo(HttpHeaders headers) {
        for (ResponseCookie cookie : cookies) {
            headers.add(HttpHeaders.SET_COOKIE, cookie.toString());
        }
    }
}
