package com.tkachenya.weather.internal;

import com.tkachenya.weather.dto.WeatherResponse;
import com.tkachenya.weather.exception.WeatherSdkException;
import com.tkachenya.weather.provider.WeatherProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class PollingServiceIT {

    private PollingService poller;

    static final class StubProvider implements WeatherProvider {
        volatile WeatherResponse next;
        final AtomicInteger calls = new AtomicInteger();

        @Override
        public WeatherResponse getCurrentWeather(String city) throws WeatherSdkException {
            calls.incrementAndGet();
            // For the test we require 'next' to be set explicitly
            return Objects.requireNonNull(next, "next response must be set");
        }
    }

    @AfterEach
    void tearDown() throws Exception {
        if (poller != null) {
            poller.close();
        }
    }

    @Test
    void pollsAndRefreshesCachedCities() throws Exception {
        // Make freshness extremely short so the entry quickly becomes stale for the poller
        WeatherCache cache = new WeatherCache(16, Duration.ofMillis(1));
        StubProvider api = new StubProvider();

        final String city = "Amsterdam";

        // Step 1: seed cache with the first provider response (calls == 1)
        api.next = new WeatherResponse(
                new WeatherResponse.Weather("Clear", "clear sky"),
                new WeatherResponse.Temperature(12.0, 11.0),
                10000,
                new WeatherResponse.Wind(2.0),
                System.currentTimeMillis() / 1000L,
                new WeatherResponse.Sys(0, 0),
                0,
                city
        );
        cache.put(city, api.getCurrentWeather(city)); // provider calls = 1

        // Step 2: prepare the second response that the poller should fetch
        api.next = new WeatherResponse(
                new WeatherResponse.Weather("Clouds", "few clouds"),
                new WeatherResponse.Temperature(14.0, 13.0),
                10000,
                new WeatherResponse.Wind(2.1),
                System.currentTimeMillis() / 1000L,
                new WeatherResponse.Sys(0, 0),
                0,
                city
        );

        // Step 3: start the poller with a short period
        poller = new PollingService(cache, api, Duration.ZERO, Duration.ofMillis(200));
        assertTrue(poller.start(), "poller should start");

        // Step 4: wait until the poller has called the provider at least once more (>= 2 total)
        final long deadlineNs = System.nanoTime() + 3_000_000_000L; // 3 seconds
        while (System.nanoTime() < deadlineNs && api.calls.get() < 2) {
            // actively wait without touching the cache;
            // touching the cache here might keep it "fresh"
            Thread.onSpinWait();
        }
        assertTrue(api.calls.get() >= 2, "poller must call provider at least once more");

        // Step 5: now read the cache once and verify the updated value
        WeatherResponse updated = cache.getIfFresh(city);
        assertNotNull(updated, "updated cache entry must be present");
        assertEquals(14.0, updated.temperature().temp(), 0.0001, "temperature must be refreshed to 14.0");
    }

    @Test
    void stopPreventsFurtherPolling() throws Exception {
        WeatherCache cache = new WeatherCache(16, Duration.ofMillis(1));
        StubProvider api = new StubProvider();

        final String city = "Amsterdam";

        // Seed cache and count the first provider call
        api.next = new WeatherResponse(
                new WeatherResponse.Weather("Clear", "clear sky"),
                new WeatherResponse.Temperature(10.0, 9.0),
                10000,
                new WeatherResponse.Wind(1.5),
                System.currentTimeMillis() / 1000L,
                new WeatherResponse.Sys(0, 0),
                0,
                city
        );
        cache.put(city, api.getCurrentWeather(city)); // provider calls = 1

        poller = new PollingService(cache, api, Duration.ZERO, Duration.ofMillis(150));
        assertTrue(poller.start(), "poller should start");

        // Let the poller tick at least once
        Thread.sleep(220);
        int before = api.calls.get();

        // Stop polling and ensure no more calls happen
        assertTrue(poller.stop(), "stop should report true on running poller");

        Thread.sleep(300);
        int after = api.calls.get();

        assertEquals(before, after, "no additional provider calls after stop()");
    }
}
