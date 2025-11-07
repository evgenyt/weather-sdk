package com.tkachenya.weather.internal;

import com.tkachenya.weather.dto.WeatherResponse;
import com.tkachenya.weather.exception.RateLimitException;
import com.tkachenya.weather.provider.WeatherProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.*;

/**
 * Background service that periodically refreshes weather data
 * for all cached cities using a {@link WeatherProvider}.
 * <p>
 * Runs on a single daemon thread and updates the associated {@link WeatherCache}
 * at fixed intervals. Thread-safe and can be started/stopped multiple times.
 */
public final class PollingService implements AutoCloseable {
    private static final Logger log = LoggerFactory.getLogger(PollingService.class);

    private static final Duration DEFAULT_INITIAL_DELAY = Duration.ZERO;
    private static final Duration DEFAULT_PERIOD        = Duration.ofMinutes(2);

    private final WeatherCache cache;
    private final WeatherProvider api;
    private final Duration initialDelay;
    private final Duration period;

    private volatile boolean running = false;
    private ScheduledThreadPoolExecutor scheduler;
    private ScheduledFuture<?> future;

    /**
     * Creates a new {@code PollingService} with default delay and period.
     *
     * @param cache target cache to update
     * @param api   provider used to fetch fresh data
     */
    public PollingService(WeatherCache cache, WeatherProvider api) {
        this(cache, api, DEFAULT_INITIAL_DELAY, DEFAULT_PERIOD);
    }

    /**
     * Creates a new {@code PollingService} with custom timing parameters.
     *
     * @param cache        target cache to update
     * @param api          weather provider
     * @param initialDelay delay before first tick
     * @param period       refresh interval
     */
    public PollingService(WeatherCache cache, WeatherProvider api, Duration initialDelay, Duration period) {
        this.cache = Objects.requireNonNull(cache, "cache");
        this.api = Objects.requireNonNull(api, "api");
        this.initialDelay = normalizeDelay(initialDelay, DEFAULT_INITIAL_DELAY);
        this.period = normalizePeriod(period, DEFAULT_PERIOD);
    }

    /**
     * Starts the background polling task.
     *
     * @return {@code true} if started successfully, {@code false} if already running
     */
    public synchronized boolean start() {
        if (running) {
            log.debug("PollingService already running");
            return false;
        }

        log.info("Starting PollingService initialDelay={} period={} cities={}",
                initialDelay, period, cache.size());

        scheduler = new ScheduledThreadPoolExecutor(1, r -> {
            Thread t = new Thread(r, "weather-poller");
            t.setDaemon(true);
            t.setUncaughtExceptionHandler((th, ex) ->
                    log.error("Uncaught exception in poller thread", ex));
            return t;
        });
        scheduler.setRemoveOnCancelPolicy(true);

        running = true;
        future = scheduler.scheduleWithFixedDelay(this::safeTick,
                initialDelay.toMillis(), period.toMillis(), TimeUnit.MILLISECONDS);

        return true;
    }

    /**
     * Stops the polling task and shuts down its executor.
     *
     * @return {@code true} if stopped successfully, {@code false} if already stopped
     */
    public synchronized boolean stop() {
        if (!running) {
            log.debug("PollingService already stopped");
            return false;
        }
        log.info("Stopping PollingService...");
        running = false;

        if (future != null) {
            future.cancel(true);
            future = null;
        }
        if (scheduler != null) {
            scheduler.shutdownNow();
            try {
                if (!scheduler.awaitTermination(5, TimeUnit.SECONDS)) {
                    log.warn("PollingService did not terminate within timeout");
                }
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                log.warn("PollingService stop interrupted");
            } finally {
                scheduler = null;
            }
        }
        log.info("PollingService stopped");
        return true;
    }

    /**
     * Equivalent to {@link #stop()}. Invoked automatically on resource cleanup.
     */
    @Override
    public void close() { stop(); }

    /**
     * Wrapper that isolates tick execution from unexpected errors.
     */
    private void safeTick() {
        try {
            tick();
        } catch (Throwable t) {
            log.error("Unexpected error in poller tick", t);
        }
    }

    /**
     * Performs one full polling cycle: iterates over all cached cities
     * and refreshes their weather data.
     */
    private void tick() {
        if (!running) return;

        Set<String> cities = cache.keys();
        if (cities.isEmpty()) {
            log.debug("Polling tick skipped: no cached cities");
            return;
        }

        Instant start = Instant.now();
        log.info("Polling tick started cities={}", cities.size());

        for (String city : cities) {
            if (!running) break;
            try {
                log.debug("Polling city='{}'...", city);
                WeatherResponse fresh = api.getCurrentWeather(city);
                cache.put(city, fresh);
                log.debug("Polling updated city='{}' temp={}C", city, fresh.temperature().temp());
            } catch (RateLimitException e) {
                log.warn("Polling rate-limited city='{}' — skipping this tick", city);
            } catch (Exception e) {
                log.error("Polling error city='{}': {}", city, e.toString(), e);
            }
        }

        long ms = Duration.between(start, Instant.now()).toMillis();
        log.info("Polling tick finished cities={} durationMs={}", cities.size(), ms);
    }

    /**
     * Ensures that initial delay is valid, otherwise substitutes the default.
     *
     * @param d   requested delay
     * @param def fallback delay
     * @return valid delay (non-null, non-negative)
     */
    private static Duration normalizeDelay(Duration d, Duration def) {
        return (d == null || d.isNegative()) ? def : d;
    }

    /**
     * Ensures that polling period is valid, otherwise substitutes the default.
     *
     * @param p   requested period
     * @param def fallback period
     * @return valid period (non-null, positive)
     */
    private static Duration normalizePeriod(Duration p, Duration def) {
        return (p == null || p.isZero() || p.isNegative()) ? def : p;
    }

    /**
     * Executes a single polling cycle synchronously (for deterministic tests).
     * <p>
     * Does not schedule background threads and does not require {@link #start()}.
     * Intended only for unit/integration testing to avoid flaky timing behavior.
     * <p>
     * Public API and production behavior are unaffected.
     */
    void runOnceForTests() {
        boolean prev = running;
        try {
            running = true;   // временно разрешаем tick()
            tick();
        } finally {
            running = prev;
        }
    }
}
