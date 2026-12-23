package io.github.benjsicam.blog.gateway.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Locale;

import io.github.benjsicam.blog.gateway.graphql.ApiException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

/**
 * Counts requests against the {@link RateLimit}s, in fixed windows in Redis: the first hit of a window starts its
 * expiry. A request over a limit fails with TOO_MANY_REQUESTS, and how long to wait.
 */
@Component
public class RateLimiter {

    private static final Logger log = LoggerFactory.getLogger(RateLimiter.class);

    private static final String KIND = "ratelimit";

    /** Counts a hit. Returns the count and the time left in the window, in milliseconds. */
    @SuppressWarnings("rawtypes")
    private static final RedisScript<List> HIT = RedisScript.of("""
            local count = redis.call('INCR', KEYS[1])
            if count == 1 then redis.call('PEXPIRE', KEYS[1], ARGV[1]) end
            return { count, redis.call('PTTL', KEYS[1]) }
            """, List.class);

    /**
     * Counts a hit against every key (ARGV: the limit and window of each key, in turn), but only if none of them is
     * used up yet: all or nothing, at once. Returns 0, or the time left in the window of a key that was used up.
     */
    private static final RedisScript<Long> RESERVE = RedisScript.of("""
            for i = 1, #KEYS do
              if tonumber(redis.call('GET', KEYS[i]) or '0') >= tonumber(ARGV[2 * i - 1]) then
                return math.max(1, redis.call('PTTL', KEYS[i]))
              end
            end
            for i = 1, #KEYS do
              if redis.call('INCR', KEYS[i]) == 1 then redis.call('PEXPIRE', KEYS[i], ARGV[2 * i]) end
            end
            return 0
            """, Long.class);

    /** Takes one hit back from every key that still counts one. */
    private static final RedisScript<Long> RELEASE = RedisScript.of("""
            for i = 1, #KEYS do
              if tonumber(redis.call('GET', KEYS[i]) or '0') > 0 then redis.call('DECR', KEYS[i]) end
            end
            return 0
            """, Long.class);

    /** A request counted against a limit, for a key. */
    public record Hit(RateLimit limit, String key) {
    }

    private final StringRedisTemplate redis;

    public RateLimiter(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /**
     * A key for an account that does not keep the email itself in Redis or in the logs: the SHA-256 of the email, as
     * typed but trimmed and in lower case, so that emails differing only in case share it.
     */
    public static String accountKey(String email) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(email.trim().toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Counts a request against each of the limits, and throws if any of them is exceeded. */
    public void consume(Hit... hits) {
        long retryAfterSeconds = 0;
        for (Hit hit : hits) {
            List<?> result = redis.execute(HIT, List.of(keyOf(hit)), String.valueOf(hit.limit().window().toMillis()));
            long count = ((Number) result.get(0)).longValue();
            long ttlMillis = ((Number) result.get(1)).longValue();
            if (count > hit.limit().limit()) {
                // The key is a client address, a hashed email or an account id, which tells nothing more than the name
                log.atWarn().addKeyValue("rateLimit", hit.limit().id()).log("Rate limit exceeded");
                retryAfterSeconds = Math.max(retryAfterSeconds, secondsOf(ttlMillis));
            }
        }
        if (retryAfterSeconds > 0) {
            throw ApiException.tooManyRequests(retryAfterSeconds);
        }
    }

    /**
     * Counts a request against every limit, at once, unless one of them is already used up: then it counts nothing,
     * and throws. For limits that only count failures: the caller gives the reservation back with {@link #reset} once
     * the request succeeds. Parallel requests cannot all pass a limit that none of them has counted against yet.
     */
    public void reserve(Hit... hits) {
        List<String> arguments = new ArrayList<>();
        for (Hit hit : hits) {
            arguments.add(String.valueOf(hit.limit().limit()));
            arguments.add(String.valueOf(hit.limit().window().toMillis()));
        }
        Long ttlMillis = redis.execute(RESERVE, keysOf(hits), arguments.toArray());
        if (ttlMillis == null || ttlMillis <= 0) {
            return;
        }
        log.atWarn()
                .addKeyValue("rateLimits", Arrays.stream(hits).map(hit -> hit.limit().id()).toList())
                .log("Rate limit exceeded");
        throw ApiException.tooManyRequests(secondsOf(ttlMillis));
    }

    /** Gives a reservation back, for a request that neither failed nor succeeded, such as one a service error ended. */
    public void release(Hit... hits) {
        redis.execute(RELEASE, keysOf(hits));
    }

    /** Clears a count, such as an account's failed logins once it logs in. */
    public void reset(Hit hit) {
        redis.delete(keyOf(hit));
    }

    private static List<String> keysOf(Hit... hits) {
        return Arrays.stream(hits).map(RateLimiter::keyOf).toList();
    }

    private static String keyOf(Hit hit) {
        return RedisKeys.key(KIND, hit.limit().id() + ":" + hit.key());
    }

    private static long secondsOf(long millis) {
        return Math.max(1, (millis + 999) / 1000);
    }
}
