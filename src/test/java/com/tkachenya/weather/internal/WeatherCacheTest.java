package com.tkachenya.weather.internal;

import com.tkachenya.weather.dto.WeatherResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class WeatherCacheTest {

    private WeatherCache cache;

    @AfterEach
    void tearDown() {
        if (cache != null) {
            cache.clear();
        }
    }

    // ---- helpers ----

    private static WeatherResponse sample(String city, double temp, String desc) {
        return new WeatherResponse(
                new WeatherResponse.Weather("Clouds", desc),
                new WeatherResponse.Temperature(temp, temp - 1),
                10000,
                new WeatherResponse.Wind(3.4),
                System.currentTimeMillis() / 1000,
                new WeatherResponse.Sys(1, 2),
                3600,
                city
        );
    }

    // ---- constructor validation ----

    @Test
    void ctor_rejectsInvalidArgs() {
        assertThrows(IllegalArgumentException.class, () -> new WeatherCache(0, Duration.ofMinutes(1)));
        assertThrows(IllegalArgumentException.class, () -> new WeatherCache(-1, Duration.ofMinutes(1)));
        assertThrows(IllegalArgumentException.class, () -> new WeatherCache(1, null));
        assertThrows(IllegalArgumentException.class, () -> new WeatherCache(1, Duration.ZERO));
        assertThrows(IllegalArgumentException.class, () -> new WeatherCache(1, Duration.ofMillis(-1)));
    }

    // ---- put / getIfFresh / normalization ----

    @Test
    void put_and_getIfFresh_returnsValue_forNormalizedKey() {
        cache = new WeatherCache(10, Duration.ofMinutes(10));

        var resp = sample("Amsterdam", 21.0, "fresh");
        cache.put("  AmStErDaM  ", resp);

        // get with different casing and spaces → normalized into the same key
        var r1 = cache.getIfFresh("amsterdam");
        var r2 = cache.getIfFresh("  AMSTERDAM  ");
        assertSame(resp, r1);
        assertSame(resp, r2);

        assertEquals(1, cache.size());
        assertEquals(Set.of("amsterdam"), cache.keys());
    }

    @Test
    void put_rejectsNulls_andBlankKey() {
        cache = new WeatherCache(10, Duration.ofMinutes(1));
        assertThrows(NullPointerException.class, () -> cache.put(null, sample("x", 1, "x")));
        assertThrows(IllegalArgumentException.class, () -> cache.put("   ", sample("x", 1, "x")));
        assertThrows(NullPointerException.class, () -> cache.put("Paris", null));
    }

    // ---- freshness & stale removal ----

    @Test
    void getIfFresh_returnsNull_whenStale_and_removesEntry() throws Exception {
        cache = new WeatherCache(10, Duration.ofMillis(50));

        cache.put("Berlin", sample("Berlin", 18.0, "t0"));
        // first call — still fresh
        assertNotNull(cache.getIfFresh("Berlin"));

        // wait until it expires
        Thread.sleep(80);
        // now should return null and remove the entry
        assertNull(cache.getIfFresh("Berlin"));
        assertEquals(0, cache.size());
        assertTrue(cache.keys().isEmpty());
    }

    @Test
    void getIfFresh_returnsCachedWithinFreshness() {
        cache = new WeatherCache(10, Duration.ofSeconds(5));
        cache.put("Paris", sample("Paris", 19.0, "ok"));

        var r1 = cache.getIfFresh("Paris");
        var r2 = cache.getIfFresh("  PARIS ");
        assertNotNull(r1);
        assertSame(r1, r2);
        assertEquals(1, cache.size());
    }

    // ---- LRU eviction ----

    @Test
    void lru_eviction_removesEldest_unaccessed() {
        cache = new WeatherCache(2, Duration.ofMinutes(10));

        cache.put("A", sample("A", 1, "a"));
        cache.put("B", sample("B", 2, "b"));

        // Accessing A makes it the most recently used (by access-order)
        assertNotNull(cache.getIfFresh("A"));

        // Adding C → should evict B (least recently used)
        cache.put("C", sample("C", 3, "c"));

        assertNull(cache.getIfFresh("B"));      // LRU entry removed
        assertNotNull(cache.getIfFresh("A"));   // still present
        assertNotNull(cache.getIfFresh("C"));   // new entry
        assertEquals(2, cache.size());
        assertEquals(Set.of("a", "c"), cache.keys()); // keys are normalized to lower-case
    }

    @Test
    void lru_eviction_withoutTouch_evictsOldestInserted() {
        cache = new WeatherCache(2, Duration.ofMinutes(10));

        cache.put("first", sample("first", 1, "x"));
        cache.put("second", sample("second", 2, "y"));
        // do not touch "first", add a third entry
        cache.put("third", sample("third", 3, "z"));

        assertNull(cache.getIfFresh("first"));          // evicted as LRU
        assertNotNull(cache.getIfFresh("second"));
        assertNotNull(cache.getIfFresh("third"));
        assertEquals(2, cache.size());
    }

    // ---- keys / size / clear ----

    @Test
    void keys_and_size_and_clear_work() {
        cache = new WeatherCache(5, Duration.ofMinutes(10));
        cache.put("Rome", sample("Rome", 25.0, "sunny"));
        cache.put("Milan", sample("Milan", 26.0, "sunny"));

        assertEquals(2, cache.size());
        assertEquals(Set.of("rome", "milan"), cache.keys());

        cache.clear();
        assertEquals(0, cache.size());
        assertTrue(cache.keys().isEmpty());
    }

    // ---- norm validation (private helper via public API paths) ----

    @Test
    void norm_validation_throws_forNullOrBlank() {
        cache = new WeatherCache(2, Duration.ofMinutes(10));
        assertThrows(NullPointerException.class, () -> cache.getIfFresh(null));
        assertThrows(IllegalArgumentException.class, () -> cache.getIfFresh("   "));
        // sanity check: keys() must never contain null
        assertFalse(cache.keys().contains(null));
    }
}
