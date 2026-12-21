package io.github.benjsicam.blog.data.cache;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.connection.SetCondition;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.data.redis.core.types.Expiration;

/**
 * A read-through cache of records by id, in Redis, shared by every replica of the service. Records are cached as JSON
 * strings, by entity and id.
 *
 * <p>Reads fail open: while Redis is down or slow, they read the database. Writes that change or delete cached
 * records fail closed: they first mark the records in Redis (for {@link #WRITE_GUARD}) and do not happen when they
 * cannot, so that a record is never cached older than its last write, whichever replica wrote it. While a record is
 * marked, reads go to the database and do not cache it.
 */
public class EntityCache {

    /**
     * How long, after a write starts and again once it ends, the written records are not cached again: longer than a
     * write or a read of the database can take, so that a read that started before the write cannot cache what it read
     * once the write is done, even if the renewal after the write fails.
     */
    public static final Duration WRITE_GUARD = Duration.ofSeconds(60);

    // Marks a record that is being written. Never a cached record, which is a JSON object
    private static final String GUARD = "";

    // Part of every key: a change to what is cached changes it, so that replicas of two versions never read each
    // other's records during a rollout
    private static final String KEY_VERSION = "v1";

    // Marks every key at once, or none
    private static final RedisScript<Long> GUARD_SCRIPT = RedisScript.of("""
            for i = 1, #KEYS do
              redis.call('SET', KEYS[i], ARGV[1], 'PX', ARGV[2])
            end
            return #KEYS
            """, Long.class);

    private static final Logger log = LoggerFactory.getLogger(EntityCache.class);

    private final StringRedisTemplate redis;

    private final String keyPrefix;

    private final Duration ttl;

    // So that an outage is logged once when it starts and once when it ends, not once per request
    private volatile boolean unavailable;

    /**
     * @param keyPrefix what every key starts with: the service's name, so that services can share a Redis
     * @param ttl how long a record stays cached
     */
    public EntityCache(StringRedisTemplate redis, String keyPrefix, Duration ttl) {
        this.redis = redis;
        this.keyPrefix = keyPrefix;
        this.ttl = ttl;
    }

    /**
     * The records of these ids, as JSON by id: those the cache holds, and the others from one call to {@code load},
     * which are then cached unless they are being written. Records that do not exist are left out.
     */
    public Map<String, String> readMany(String entity, List<String> ids,
            Function<List<String>, Map<String, String>> load) {
        if (ids.isEmpty()) {
            return Map.of();
        }

        List<String> keys = ids.stream().map(id -> key(entity, id)).toList();
        List<String> values = get(keys);

        if (values == null) {
            return load.apply(ids);
        }

        Map<String, String> found = new LinkedHashMap<>();
        List<String> missing = new ArrayList<>();
        List<String> fillable = new ArrayList<>();

        for (int i = 0; i < ids.size(); i++) {
            String value = values.get(i);
            if (value == null) {
                missing.add(ids.get(i));
                fillable.add(ids.get(i));
            } else if (value.equals(GUARD)) {
                // Being written: read from the database, and not cached
                missing.add(ids.get(i));
            } else {
                found.put(ids.get(i), value);
            }
        }

        if (!missing.isEmpty()) {
            Map<String, String> loaded = load.apply(missing);
            found.putAll(loaded);
            fill(entity, loaded, fillable);
        }

        return found;
    }

    /**
     * Runs a write that changes or deletes the records of these ids, and uncaches them. The write does not run if they
     * cannot be uncached: {@link CacheUnavailableException}.
     */
    public <T> T write(String entity, Collection<String> ids, Supplier<T> write) {
        if (ids.isEmpty()) {
            return write.get();
        }

        try {
            guard(entity, ids);
        } catch (DataAccessException exception) {
            becameUnavailable(exception);
            throw new CacheUnavailableException(exception);
        }

        try {
            return write.get();
        } finally {
            // Again, in case the write took long: a read that started during the write must not cache what it read
            try {
                guard(entity, ids);
            } catch (DataAccessException exception) {
                log.warn("Cache write guard not renewed for {}", entity, exception);
            }
        }
    }

    private String key(String entity, String id) {
        return keyPrefix + entity + ":" + KEY_VERSION + ":" + id;
    }

    /** The cached values (null where there is none), or null when Redis cannot be reached. */
    private List<String> get(List<String> keys) {
        try {
            List<String> values = redis.opsForValue().multiGet(keys);
            becameAvailable();
            return values;
        } catch (DataAccessException exception) {
            becameUnavailable(exception);
            return null;
        }
    }

    private void fill(String entity, Map<String, String> loaded, List<String> fillable) {
        List<String> ids = fillable.stream().filter(loaded::containsKey).toList();
        if (ids.isEmpty()) {
            return;
        }
        try {
            redis.executePipelined((RedisCallback<Object>) connection -> {
                for (String id : ids) {
                    // NX: a write that started since the miss has marked the key, and wins
                    connection.stringCommands().set(bytes(key(entity, id)), bytes(loaded.get(id)),
                            SetCondition.ifAbsent(), Expiration.from(ttl));
                }
                return null;
            });
        } catch (DataAccessException exception) {
            log.warn("Cache fill failed for {}", entity, exception);
        }
    }

    private void guard(String entity, Collection<String> ids) {
        List<String> keys = ids.stream().map(id -> key(entity, id)).toList();
        redis.execute(GUARD_SCRIPT, keys, GUARD, String.valueOf(WRITE_GUARD.toMillis()));
    }

    private void becameUnavailable(DataAccessException exception) {
        if (!unavailable) {
            unavailable = true;
            log.warn("Cache unavailable: reading from the database", exception);
        }
    }

    private void becameAvailable() {
        if (unavailable) {
            unavailable = false;
            log.info("Cache available again");
        }
    }

    private static byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }
}
