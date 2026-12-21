package io.github.benjsicam.blog.gateway.auth;

/**
 * The Redis keys of the gateway's own state (rate limits, refresh token sessions, token versions, password resets),
 * which every replica shares: each starts with the gateway's prefix, then the kind of state.
 */
final class RedisKeys {

    static final String PREFIX = "gateway:";

    private RedisKeys() {
    }

    static String key(String kind, String id) {
        return PREFIX + kind + ":" + id;
    }
}
