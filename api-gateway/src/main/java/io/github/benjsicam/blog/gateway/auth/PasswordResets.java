package io.github.benjsicam.blog.gateway.auth;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

import io.github.benjsicam.blog.gateway.config.GatewayProperties;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Password reset tokens, in Redis so that every gateway replica knows them. A token is the account's id and 256 random
 * bits, sent only in the mail: Redis keeps the SHA-256 of the token, so that a copy of Redis does not give working
 * links. Each account has one key, which holds its one valid token: a new request replaces the previous link, and every
 * change (create, use, revoke) is a single atomic Redis command or script. A token being used moves to a pending key,
 * so that a failed reset can put it back as it was, and a revoke meanwhile still revokes it. A token works once, for
 * {@link #TTL}.
 */
@Component
public class PasswordResets {

    /** How long a password reset link works. */
    public static final Duration TTL = Duration.ofMinutes(30);

    private static final String KIND = "password-reset";

    private static final String PENDING_KIND = "password-reset-pending";

    private static final int TOKEN_BYTES = 32;

    /**
     * Uses up a token: if the account's reset key holds the token's hash, moves it to the account's pending key, with
     * the time it had left, and says whether it did. A reset in progress keeps it there until it succeeds or fails.
     */
    private static final RedisScript<Long> CONSUME = RedisScript.of("""
            if redis.call('GET', KEYS[1]) ~= ARGV[1] then return 0 end
            redis.call('RENAME', KEYS[1], KEYS[2])
            return 1
            """, Long.class);

    /**
     * Puts a used token back, with its original deadline: only while it is still pending (not revoked or expired) and
     * the account has had no new link since.
     */
    private static final RedisScript<Long> RESTORE = RedisScript.of("""
            if redis.call('GET', KEYS[2]) ~= ARGV[1] or redis.call('EXISTS', KEYS[1]) == 1 then return 0 end
            redis.call('RENAME', KEYS[2], KEYS[1])
            return 1
            """, Long.class);

    /** Forgets a used token once its reset has succeeded, unless another reset has used a newer one since. */
    private static final RedisScript<Long> DISCARD = RedisScript.of("""
            if redis.call('GET', KEYS[1]) == ARGV[1] then redis.call('DEL', KEYS[1]) end
            return 1
            """, Long.class);

    private final SecureRandom random = new SecureRandom();

    private final StringRedisTemplate redis;

    private final URI resetPage;

    public PasswordResets(StringRedisTemplate redis, GatewayProperties properties) {
        this.redis = redis;
        this.resetPage = properties.passwordResetUrl();
    }

    /** Creates the account's reset token, replacing any earlier one, and returns the link to send it in. */
    public String create(String userId) {
        byte[] secret = new byte[TOKEN_BYTES];
        random.nextBytes(secret);
        String token = userId + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(secret);

        redis.opsForValue().set(RedisKeys.key(KIND, userId), hash(token), TTL);

        return UriComponentsBuilder.fromUri(resetPage).replaceQueryParam("token", token).build().toUriString();
    }

    /**
     * Uses up a token, at once, so that two requests cannot both use it: its claim, or nothing if the token is unknown,
     * expired, replaced or already used.
     */
    public Optional<Claim> consume(String token) {
        int separator = token.lastIndexOf('.');
        if (separator <= 0) {
            return Optional.empty();
        }
        String userId = token.substring(0, separator);
        String tokenHash = hash(token);
        Long consumed = redis.execute(CONSUME, keysOf(userId), tokenHash);
        if (consumed == null || consumed != 1) {
            return Optional.empty();
        }
        return Optional.of(new Claim(userId, tokenHash));
    }

    /** Revokes the account's reset link, if it has one: after its password or email changes, an older link must not work. */
    public void revoke(String userId) {
        redis.delete(keysOf(userId));
    }

    private List<String> keysOf(String userId) {
        return List.of(RedisKeys.key(KIND, userId), RedisKeys.key(PENDING_KIND, userId));
    }

    private static String hash(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A used token: its account, and what to do with it once the reset has succeeded or failed. */
    public final class Claim {

        private final String userId;

        private final String tokenHash;

        private Claim(String userId, String tokenHash) {
            this.userId = userId;
            this.tokenHash = tokenHash;
        }

        public String userId() {
            return userId;
        }

        /**
         * Makes the token work again, until its original deadline, unless it was revoked or the account has had a new
         * link since: for a reset that failed before the password changed.
         */
        public void restore() {
            redis.execute(RESTORE, keysOf(userId), tokenHash);
        }

        /** Forgets the token for good, once the password has changed. */
        public void discard() {
            redis.execute(DISCARD, List.of(RedisKeys.key(PENDING_KIND, userId)), tokenHash);
        }
    }
}
