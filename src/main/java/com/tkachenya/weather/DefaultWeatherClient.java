package com.tkachenya.weather;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tkachenya.weather.internal.WeatherCache;
import com.tkachenya.weather.provider.OpenWeatherProvider;
import com.tkachenya.weather.dto.WeatherResponse;
import com.tkachenya.weather.exception.NotFoundException;
import com.tkachenya.weather.exception.WeatherSdkException;
import com.tkachenya.weather.internal.PollingService;
import com.tkachenya.weather.provider.WeatherProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static com.tkachenya.weather.Util.mask;

/**
 * Default implementation of {@link WeatherClient} that communicates with
 * the OpenWeather API and maintains an in-memory cache.
 * <p>
 * Supports two modes:
 * <ul>
 *   <li>{@link WeatherMode#ON_DEMAND} – fetches weather data on each call</li>
 *   <li>{@link WeatherMode#POLLING} – uses a background {@link PollingService}
 *       to periodically refresh cached data</li>
 * </ul>
 * <p>
 * This implementation returns JSON text for current weather requests to simplify
 * consumption by external clients that expect serialized payloads.
 */
public final class DefaultWeatherClient implements WeatherClient {
    private static final Logger log = LoggerFactory.getLogger(DefaultWeatherClient.class);

    /** Shared JSON mapper; modules are auto-registered (Java time, etc.). */
    private static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules();

    /** Maximum data freshness interval for cached weather responses. */
    public static final Duration FRESHNESS = Duration.ofMinutes(10);

    private final String apiKey;
    private final WeatherMode mode;
    private final WeatherCache cache;
    private final WeatherProvider api;
    private final PollingService poller;
    private boolean closed = false;

    /**
     * Creates a new {@code DefaultWeatherClient} for the given API key and mode.
     *
     * @param apiKey the OpenWeather API key
     * @param mode   the desired operating mode (ON_DEMAND or POLLING)
     * @throws RuntimeException if {@link PollingService} fails to start
     */
    DefaultWeatherClient(String apiKey, WeatherMode mode) {
        this.apiKey = apiKey;
        this.mode   = (mode == null) ? WeatherMode.ON_DEMAND : mode;

        this.cache  = new WeatherCache(10, FRESHNESS);
        this.api    = new OpenWeatherProvider(this.apiKey);

        this.poller = (this.mode == WeatherMode.POLLING)
                ? new PollingService(cache, api)
                : null;

        log.info("WeatherClient created mode={} freshness={} pollerEnabled={} apiKey={}",
                this.mode, FRESHNESS, (poller != null), mask(this.apiKey));

        if (poller != null) {
            try {
                poller.start();
                log.info("PollingService started");
            } catch (Exception e) {
                log.error("Failed to start PollingService: {}", e.toString(), e);
                throw e;
            }
        }
    }

    /**
     * Package-private constructor used for testing.
     * <p>
     * Allows injection of mock or fake dependencies such as {@link WeatherCache},
     * {@link WeatherProvider} or {@link PollingService} to isolate network and timing behavior.
     * <p>
     * This constructor is not part of the public API and should never be used directly
     * in production code. It exists only to simplify unit testing.
     *
     * @param apiKey  API key (non-null)
     * @param mode    client mode (ON_DEMAND or POLLING)
     * @param cache   custom {@link WeatherCache} implementation or test double
     * @param api     custom {@link WeatherProvider} implementation or mock
     * @param poller  optional {@link PollingService} (used only in POLLING mode)
     */
    DefaultWeatherClient(String apiKey,
                         WeatherMode mode,
                         WeatherCache cache,
                         WeatherProvider api,
                         PollingService poller) {
        this.apiKey = apiKey;
        this.mode   = (mode == null) ? WeatherMode.ON_DEMAND : mode;
        this.cache  = cache;
        this.api    = api;
        this.poller = (this.mode == WeatherMode.POLLING) ? poller : null;

        log.info("WeatherClient (test) created mode={} pollerInjected={} apiKey={}",
                this.mode, (poller != null), mask(this.apiKey));

        if (poller != null && this.mode == WeatherMode.POLLING) {
            try {
                poller.start();
                log.info("PollingService (test) started");
            } catch (Exception e) {
                log.error("Failed to start PollingService (test): {}", e.toString(), e);
                throw e;
            }
        }
    }

    /**
     * Returns the current weather for the specified city as a JSON string.
     * <p>
     * The result may be served from cache if it is still fresh; otherwise
     * a new request to the provider is made. The JSON schema corresponds
     * to the {@link WeatherResponse} record produced by the provider.
     *
     * @param city city name (non-null and non-empty)
     * @return JSON string with current weather data (UTF-8 safe)
     * @throws NotFoundException     if the city is not found
     * @throws WeatherSdkException   if provider communication or JSON serialization fails
     * @throws IllegalStateException if this client has been closed
     */
    @Override
    public String getCurrentWeather(String city) throws WeatherSdkException {
        ensureActive();
        final String input = normalizeCity(city);

        // Generate correlation ID if none present
        String requestId = MDC.get("requestId");
        boolean addedRequestId = false;
        if (requestId == null) {
            requestId = UUID.randomUUID().toString();
            MDC.put("requestId", requestId);
            addedRequestId = true;
        }

        Instant start = Instant.now();
        log.info("getCurrentWeather started city='{}' mode={}", input, mode);

        try {
            WeatherResponse cached = cache.getIfFresh(input);
            if (cached != null) {
                long ms = Duration.between(start, Instant.now()).toMillis();
                log.debug("cache HIT city='{}' name='{}' temp={}C durationMs={}",
                        input, cached.name(), cached.temperature().temp(), ms);
                return toJson(cached);
            }

            log.debug("cache MISS city='{}'", input);
            WeatherResponse fresh = api.getCurrentWeather(input);
            cache.put(input, fresh);

            long ms = Duration.between(start, Instant.now()).toMillis();
            log.info("getCurrentWeather finished city='{}' name='{}' temp={}C durationMs={}",
                    input, fresh.name(), fresh.temperature().temp(), ms);

            return toJson(fresh);
        } catch (NotFoundException e) {
            log.warn("City not found city='{}' message='{}'", input, e.getMessage());
            throw e;
        } catch (WeatherSdkException e) {
            log.error("WeatherSdkException city='{}' message='{}'", input, e.getMessage());
            throw e;
        } catch (RuntimeException e) {
            log.error("Unexpected runtime error city='{}' error='{}'", input, e.toString(), e);
            throw e;
        } finally {
            if (addedRequestId) MDC.remove("requestId");
        }
    }

    /**
     * Converts a {@link WeatherResponse} to a compact JSON string.
     *
     * @param response the response to serialize
     * @return JSON string
     * @throws WeatherSdkException if serialization fails
     */
    private static String toJson(WeatherResponse response) throws WeatherSdkException {
        try {
            return JSON.writeValueAsString(response);
        } catch (JsonProcessingException e) {
            throw new WeatherSdkException("Failed to serialize weather response to JSON", e);
        }
    }

    /**
     * Stops background polling (if active) and releases resources.
     * Multiple invocations are safe.
     */
    @Override
    public void close() {
        if (!closed) {
            closed = true;
            log.info("WeatherClient closing...");
            if (poller != null) {
                try {
                    poller.stop();
                    log.info("PollingService stopped");
                } catch (Exception e) {
                    log.warn("Error on PollingService stop: {}", e.toString(), e);
                }
            }
            log.info("WeatherClient closed");
        } else {
            log.debug("close() called but client already closed");
        }
    }

    /**
     * Returns the client’s current {@link WeatherMode}.
     *
     * @return the operational mode
     */
    @Override
    public WeatherMode getMode() {
        return mode;
    }

    /**
     * Ensures this client is still active.
     *
     * @throws IllegalStateException if the client has already been closed
     */
    private void ensureActive() {
        if (closed) {
            log.warn("Access on closed client");
            throw new IllegalStateException("WeatherClient is closed");
        }
    }

    /**
     * Validates and trims a city name.
     *
     * @param city city name
     * @return normalized non-empty name
     * @throws NotFoundException  if the name is empty
     * @throws NullPointerException if {@code city} is null
     */
    private static String normalizeCity(String city) throws NotFoundException {
        if (city == null) throw new NullPointerException("city");
        String c = city.trim();
        if (c.isEmpty()) throw new NotFoundException("City is empty");
        return c;
    }
}
