package com.tkachenya.weather.internal;

import com.tkachenya.weather.dto.WeatherResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Simple in-memory cache for {@link WeatherResponse} objects with
 * time-based freshness and LRU eviction policy.
 * <p>
 * Thread-safe via synchronized access to all public methods.
 */
public final class WeatherCache {
    private static final Logger log = LoggerFactory.getLogger(WeatherCache.class);

    private final int capacity;
    private final Duration freshness;
    private final LinkedHashMap<String, Entry> map;

    /**
     * Creates a new {@code WeatherCache} with the given capacity and freshness period.
     *
     * @param capacity  maximum number of entries before LRU eviction
     * @param freshness time window during which a cached value is considered fresh
     * @throws IllegalArgumentException if capacity ≤ 0 or freshness is null/zero/negative
     */
    public WeatherCache(int capacity, Duration freshness) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("capacity must be > 0");
        }
        if (freshness == null || freshness.isZero() || freshness.isNegative()) {
            throw new IllegalArgumentException("freshness must be positive");
        }
        this.capacity = capacity;
        this.freshness = freshness;

        this.map = new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, Entry> eldest) {
                boolean evict = size() > WeatherCache.this.capacity;
                if (evict && eldest != null) {
                    log.debug("cache EVICT (LRU) key='{}' ts={}", eldest.getKey(), eldest.getValue().ts);
                }
                return evict;
            }
        };

        log.info("WeatherCache created capacity={} freshness={}", this.capacity, this.freshness);
    }

    /**
     * Returns a cached value if present and still fresh.
     *
     * @param key cache key (city name)
     * @return cached {@link WeatherResponse} or {@code null} if absent or stale
     * @throws NullPointerException     if {@code key} is null
     * @throws IllegalArgumentException if {@code key} is blank
     */
    public synchronized WeatherResponse getIfFresh(String key) {
        final String k = norm(key);
        final Entry e = map.get(k);
        if (e == null) {
            log.debug("cache MISS (absent) key='{}'", k);
            return null;
        }

        Duration age = Duration.between(e.ts, Instant.now());
        if (age.compareTo(freshness) <= 0) {
            log.debug("cache HIT key='{}' ageMs={} size={}", k, age.toMillis(), map.size());
            return e.value;
        }

        map.remove(k);
        log.debug("cache STALE key='{}' ageMs={} removed", k, age.toMillis());
        return null;
    }

    /**
     * Stores or updates a value in the cache.
     *
     * @param key   cache key (city name)
     * @param value weather response to store
     * @throws NullPointerException     if {@code key} or {@code value} is null
     * @throws IllegalArgumentException if {@code key} is blank
     */
    public synchronized void put(String key, WeatherResponse value) {
        final String k = norm(key);
        if (value == null) throw new NullPointerException("value");
        boolean update = map.containsKey(k);
        map.put(k, new Entry(value));
        log.debug("cache PUT key='{}' {} size={}", k, update ? "update" : "insert", map.size());
    }

    /**
     * Returns a snapshot of all cached keys.
     *
     * @return a set of city names currently in cache
     */
    public synchronized Set<String> keys() {
        return new LinkedHashSet<>(map.keySet());
    }

    /**
     * Returns the number of entries currently stored.
     *
     * @return cache size
     */
    public synchronized int size() {
        return map.size();
    }

    /**
     * Clears all entries from the cache.
     */
    public synchronized void clear() {
        int before = map.size();
        map.clear();
        log.info("cache CLEAR removed={} nowSize=0", before);
    }

    /**
     * Normalizes city names by trimming and lowercasing.
     *
     * @param city input city name
     * @return normalized lowercase name
     * @throws NullPointerException     if {@code city} is null
     * @throws IllegalArgumentException if {@code city} is empty
     */
    private static String norm(String city) {
        if (city == null) throw new NullPointerException("city");
        final String trimmed = city.trim();
        if (trimmed.isEmpty()) throw new IllegalArgumentException("city must be non-empty");
        return trimmed.toLowerCase(Locale.ROOT);
    }

    /**
     * Internal cache entry holding a value and its timestamp.
     */
    private static final class Entry {
        final WeatherResponse value;
        final Instant ts;

        Entry(WeatherResponse v) {
            this.value = v;
            this.ts = Instant.now();
        }
    }
}
