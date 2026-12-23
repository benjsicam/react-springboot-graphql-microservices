package io.github.benjsicam.blog.gateway.auth;

import java.time.Duration;
import java.util.List;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

/**
 * The server-side state of refresh tokens. A login starts a session (the token's {@code fam} claim), which holds the id
 * ({@code jti}) of its one valid refresh token. Refreshing replaces that token with a new one; logging out deletes the
 * session. A key expires with its token, so Redis keeps no session longer than its last token is valid.
 */
@Component
public class RefreshSessions {

    private static final String KIND = "refresh";

    /**
     * Moves a session to its next token, only if the token presented is its current one. Any other token of the session
     * is one that was already used: a copy, possibly stolen, so the whole session is revoked.
     */
    private static final RedisScript<Long> ROTATE = RedisScript.of("""
            local current = redis.call('GET', KEYS[1])
            if current == ARGV[1] then
              redis.call('SET', KEYS[1], ARGV[2], 'PX', ARGV[3])
              return 1
            end
            if current then redis.call('DEL', KEYS[1]) end
            return 0
            """, Long.class);

    private final StringRedisTemplate redis;

    public RefreshSessions(StringRedisTemplate redis) {
        this.redis = redis;
    }

    public void start(String session, String tokenId, Duration ttl) {
        redis.opsForValue().set(RedisKeys.key(KIND, session), tokenId, ttl);
    }

    /** Whether tokenId was the session's current token, now replaced by nextTokenId. If not, the session is revoked. */
    public boolean rotate(String session, String tokenId, String nextTokenId, Duration ttl) {
        Long rotated = redis.execute(ROTATE, List.of(RedisKeys.key(KIND, session)), tokenId, nextTokenId,
                String.valueOf(ttl.toMillis()));
        return rotated != null && rotated == 1;
    }

    public void revoke(String session) {
        redis.delete(RedisKeys.key(KIND, session));
    }
}
