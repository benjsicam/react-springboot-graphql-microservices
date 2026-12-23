package io.github.benjsicam.blog.gateway.auth;

import java.time.Duration;

/**
 * The rate limits of the gateway, counted in Redis, so that they hold across every replica. Each one allows so many
 * requests in a fixed window, per key (a client address, an account, or both):
 * <ul>
 * <li>login: every attempt per client address, against password spraying. Failed attempts only, per account (the
 * email as typed, known or not) and client address, against guessing one account's password; and per account from
 * every address, at a higher limit, against guessing it from many addresses. Someone else's wrong passwords then lock
 * the owner out only after the higher limit. A successful login clears its account's counts.</li>
 * <li>signup: per client address, against mass account creation and probing for taken emails.</li>
 * <li>refreshToken: per client address.</li>
 * <li>updateEmail and updatePassword: per account, together, since both check the current password: against guessing
 * it with a stolen access token. A successful update clears the count.</li>
 * <li>forgotPassword: per client address, and per account (the email as typed, known or not), so that nobody can flood
 * an inbox with reset mails.</li>
 * <li>resetPassword: per client address.</li>
 * <li>search: per client address, as each search costs an OpenSearch query.</li>
 * </ul>
 */
public enum RateLimit {
    LOGIN_PER_IP("loginPerIp", 50, Duration.ofMinutes(15)),
    LOGIN_FAILURES_PER_ACCOUNT_AND_IP("loginFailuresPerAccountAndIp", 10, Duration.ofMinutes(15)),
    LOGIN_FAILURES_PER_ACCOUNT("loginFailuresPerAccount", 100, Duration.ofMinutes(15)),
    SIGNUP_PER_IP("signupPerIp", 10, Duration.ofMinutes(60)),
    REFRESH_PER_IP("refreshPerIp", 120, Duration.ofMinutes(15)),
    PASSWORD_CHECK_PER_ACCOUNT("passwordCheckPerAccount", 10, Duration.ofMinutes(15)),
    FORGOT_PASSWORD_PER_IP("forgotPasswordPerIp", 10, Duration.ofMinutes(60)),
    FORGOT_PASSWORD_PER_ACCOUNT("forgotPasswordPerAccount", 3, Duration.ofMinutes(60)),
    RESET_PASSWORD_PER_IP("resetPasswordPerIp", 20, Duration.ofMinutes(15)),
    SEARCH_PER_IP("searchPerIp", 120, Duration.ofMinutes(1));

    private final String id;

    private final int limit;

    private final Duration window;

    RateLimit(String id, int limit, Duration window) {
        this.id = id;
        this.limit = limit;
        this.window = window;
    }

    /** The name of the limit in its Redis keys and in the logs. */
    public String id() {
        return id;
    }

    /** Requests allowed in a window. */
    public int limit() {
        return limit;
    }

    public Duration window() {
        return window;
    }

    /** A request counted against this limit, for this key. */
    public RateLimiter.Hit hit(String key) {
        return new RateLimiter.Hit(this, key);
    }
}
