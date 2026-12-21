package io.github.benjsicam.blog.gateway.auth;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * A version per account, carried by its access and refresh tokens (the {@code ver} claim). Raising it makes every token
 * issued before invalid at once, on every replica: all sessions are revoked. Accounts start at version 0, so only
 * accounts whose tokens were revoked have a key. The key does not expire: if it did, the version would go back to 0
 * while tokens with the higher one were still in use.
 */
@Component
public class TokenVersions {

    private static final String KIND = "token-version";

    private final StringRedisTemplate redis;

    public TokenVersions(StringRedisTemplate redis) {
        this.redis = redis;
    }

    public long current(String userId) {
        String version = redis.opsForValue().get(RedisKeys.key(KIND, userId));
        return version == null ? 0 : Long.parseLong(version);
    }

    /** Revokes every token of the account, and returns the version of the tokens issued from now on. */
    public long revokeAll(String userId) {
        Long version = redis.opsForValue().increment(RedisKeys.key(KIND, userId));
        return version == null ? 0 : version;
    }
}
