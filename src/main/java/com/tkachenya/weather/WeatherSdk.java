package com.tkachenya.weather;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.tkachenya.weather.Util.mask;

/**
 * SDK entry point and singleton registry for {@link WeatherClient}s keyed by API key.
 * Provides static helpers to obtain, delete, and shutdown clients.
 */
public final class WeatherSdk implements AutoCloseable {
    private static final Logger log = LoggerFactory.getLogger(WeatherSdk.class);

    private static final WeatherSdk INSTANCE = new WeatherSdk();

    static {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try {
                log.info("JVM shutdown hook: closing WeatherSdk...");
                INSTANCE.close();
                log.info("WeatherSdk closed by JVM shutdown hook");
            } catch (Exception e) {
                log.warn("Error during WeatherSdk shutdown hook: {}", e.toString(), e);
            }
        }, "weather-sdk-shutdown"));
    }

    private final Map<String, WeatherClient> clients = new ConcurrentHashMap<>();
    private final AtomicBoolean closed = new AtomicBoolean(false);

    private WeatherSdk() {
        log.info("WeatherSdk initialized");
    }

    /**
     * Returns a {@link WeatherClient} for the given API key and mode.
     * Reuses an existing client if one is already registered with the same mode.
     *
     * @param apiKey non-empty OpenWeather API key
     * @param mode   desired client mode (e.g. ON_DEMAND or POLLING)
     * @return a managed {@link WeatherClient} instance
     * @throws IllegalStateException if SDK is closed or a client with a different mode already exists
     * @throws NullPointerException  if apiKey or mode is null
     * @throws IllegalArgumentException if apiKey is blank
     */
    public static WeatherClient get(String apiKey, WeatherMode mode) {
        return INSTANCE.getClient(apiKey, mode);
    }

    /**
     * Removes and closes the client for the given API key, if present.
     *
     * @param apiKey non-empty API key
     * @throws IllegalStateException if SDK is closed
     * @throws NullPointerException  if apiKey is null
     * @throws IllegalArgumentException if apiKey is blank
     */
    public static void delete(String apiKey) {
        INSTANCE.deleteClient(apiKey);
    }

    /**
     * Closes the SDK and all registered clients.
     * After shutdown, any subsequent calls to {@link #get(String, WeatherMode)} will fail.
     */
    public static void shutdown() {
        INSTANCE.close();
    }

    /**
     * Closes all managed clients and marks this SDK as closed.
     * Multiple invocations are safe; subsequent calls are no-ops.
     */
    @Override
    public void close() {
        if (closed.compareAndSet(false, true)) {
            int size = clients.size();
            log.info("Closing WeatherSdk: clients={}", size);
            clients.values().forEach(c -> {
                try { c.close(); }
                catch (Exception e) { log.warn("Error closing client: {}", e.toString(), e); }
            });
            clients.clear();
            log.info("WeatherSdk closed");
        } else {
            log.debug("close() called but WeatherSdk already closed");
        }
    }

    /**
     * Internal factory/registry method. Creates or reuses a client bound to the API key.
     *
     * @param apiKey non-empty API key
     * @param mode   requested mode
     * @return existing or newly created client
     * @throws IllegalStateException if SDK is closed or mode conflicts with existing client
     */
    private WeatherClient getClient(String apiKey, WeatherMode mode) {
        ensureOpen();

        final String key = normalizeApiKey(apiKey);
        final WeatherMode requested = Objects.requireNonNull(mode, "mode");

        log.info("Get client requested mode={} apiKey={}", requested, mask(key));

        WeatherClient client = clients.compute(key, (k, existing) -> {
            if (existing != null) {
                if (existing.getMode() != requested) {
                    String msg = "Client for apiKey already exists with mode=" + existing.getMode()
                            + ". Delete it first via WeatherSdk.delete(apiKey).";
                    log.warn("Mode conflict for apiKey={}: existing={} requested={}",
                            mask(k), existing.getMode(), requested);
                    throw new IllegalStateException(msg);
                }
                log.debug("Reusing existing client apiKey={} mode={}", mask(k), existing.getMode());
                return existing;
            }
            log.info("Creating new client apiKey={} mode={}", mask(k), requested);
            return new DefaultWeatherClient(k, requested);
        });

        log.debug("Client ready apiKey={} mode={}", mask(key), client.getMode());
        return client;
    }

    /**
     * Removes the client associated with the API key and closes it if present.
     *
     * @param apiKey non-empty API key
     * @throws IllegalStateException if SDK is closed
     */
    private void deleteClient(String apiKey) {
        ensureOpen();
        final String key = normalizeApiKey(apiKey);

        log.info("Delete client requested apiKey={}", mask(key));
        WeatherClient removed = clients.remove(key);
        if (removed != null) {
            try {
                removed.close();
                log.info("Client removed and closed apiKey={}", mask(key));
            } catch (Exception e) {
                log.warn("Error closing removed client apiKey={}: {}", mask(key), e.toString(), e);
            }
        } else {
            log.debug("No client to remove for apiKey={}", mask(key));
        }
    }

    /**
     * Ensures the SDK is not closed.
     *
     * @throws IllegalStateException if the SDK has been closed
     */
    private void ensureOpen() {
        if (closed.get()) {
            log.warn("WeatherSdk is closed");
            throw new IllegalStateException("WeatherSdk is closed");
        }
    }

    /**
     * Validates and trims the API key.
     *
     * @param apiKey API key to validate
     * @return trimmed API key
     * @throws NullPointerException     if apiKey is null
     * @throws IllegalArgumentException if apiKey is blank
     */
    private static String normalizeApiKey(String apiKey) {
        if (apiKey == null) throw new NullPointerException("apiKey");
        String s = apiKey.trim();
        if (s.isEmpty()) throw new IllegalArgumentException("apiKey must be non-empty");
        return s;
    }
}
