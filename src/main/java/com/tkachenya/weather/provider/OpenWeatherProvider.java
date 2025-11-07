package com.tkachenya.weather.provider;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tkachenya.weather.dto.WeatherResponse;
import com.tkachenya.weather.exception.ApiErrorException;
import com.tkachenya.weather.exception.NotFoundException;
import com.tkachenya.weather.exception.RateLimitException;
import com.tkachenya.weather.exception.WeatherSdkException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

import static com.tkachenya.weather.Util.mask;

/**
 * {@link WeatherProvider} implementation using OpenWeather REST API.
 * <p>
 * Performs two sequential HTTP calls:
 * <ol>
 *   <li>Geocoding API: resolve city name into coordinates</li>
 *   <li>Current Weather API: fetch weather by coordinates</li>
 * </ol>
 * Maps API responses into SDK {@link WeatherResponse} and converts API/HTTP errors
 * into domain exceptions.
 *
 * <p><b>Testing</b>: this class provides a package-private constructor that allows
 * injecting a custom {@link HttpClient}, overriding base URLs, and reusing a shared
 * {@link ObjectMapper}. This enables stable unit/integration tests (e.g., WireMock)
 * without changing the public API.
 */
public final class OpenWeatherProvider implements WeatherProvider {
    private static final Logger log = LoggerFactory.getLogger(OpenWeatherProvider.class);

    /** Production base URLs (constants). */
    private static final String GEO_URL_DEFAULT = "https://api.openweathermap.org/geo/1.0/direct";
    private static final String WEATHER_URL_DEFAULT = "https://api.openweathermap.org/data/2.5/weather";

    private final String geoUrl;
    private final String weatherUrl;

    private final String apiKey;
    private final HttpClient http;
    private final ObjectMapper om;

    /**
     * Creates a new provider with default HTTP client and production URLs.
     *
     * @param apiKey valid OpenWeather API key (non-null, non-empty)
     */
    public OpenWeatherProvider(String apiKey) {
        this(apiKey,
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build(),
                GEO_URL_DEFAULT,
                WEATHER_URL_DEFAULT,
                new ObjectMapper());
    }

    /**
     * Package-private constructor for tests.
     * <p>
     * Allows overriding HTTP client and base URLs (e.g., to point to WireMock),
     * and supplying a shared {@link ObjectMapper}.
     *
     * @param apiKey         OpenWeather API key
     * @param http           custom HTTP client (if null, a default client is created)
     * @param geoBaseUrl     base URL for geocoding endpoint (full path); if null → production URL
     * @param weatherBaseUrl base URL for weather endpoint (full path); if null → production URL
     * @param om             custom mapper (if null, a new mapper is created)
     */
    OpenWeatherProvider(String apiKey,
                        HttpClient http,
                        String geoBaseUrl,
                        String weatherBaseUrl,
                        ObjectMapper om) {
        this.apiKey = apiKey;
        this.http = (http != null) ? http : HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        this.geoUrl = (geoBaseUrl != null) ? geoBaseUrl : GEO_URL_DEFAULT;
        this.weatherUrl = (weatherBaseUrl != null) ? weatherBaseUrl : WEATHER_URL_DEFAULT;
        this.om = (om != null) ? om : new ObjectMapper();
    }

    /**
     * Fetches current weather data for the given city using OpenWeather endpoints.
     *
     * @param city target city name (non-null and non-empty)
     * @return a {@link WeatherResponse} with current weather information
     * @throws NotFoundException    if the city cannot be resolved/found
     * @throws RateLimitException   if OpenWeather rate limits the request (HTTP 429)
     * @throws WeatherSdkException  for I/O, parsing, or unexpected errors
     */
    @Override
    public WeatherResponse getCurrentWeather(String city) throws WeatherSdkException {
        String requestId = UUID.randomUUID().toString();
        MDC.put("requestId", requestId);
        Instant start = Instant.now();

        log.info("Fetch current weather started city='{}'", city);
        try {
            // 1) Geocoding: resolve name -> lat/lon
            var geoUri = URI.create(geoUrl + "?q=" + enc(city) + "&limit=1&appid=" + enc(apiKey));
            if (log.isDebugEnabled()) {
                log.debug("Geocoding request uri='{}' apiKey='{}'", geoUri, mask(apiKey));
            }

            var geoRes = send(geoUri);
            JsonNode arr = om.readTree(geoRes);
            if (!arr.isArray() || arr.isEmpty()) {
                log.warn("Geocoding returned empty result city='{}'", city);
                throw new NotFoundException("City not found: " + city);
            }
            double lat = arr.get(0).path("lat").asDouble();
            double lon = arr.get(0).path("lon").asDouble();
            log.info("Geocoding resolved city='{}' lat={} lon={}", city, lat, lon);

            // 2) Weather by coordinates (normalize lat/lon formatting)
            var weatherUri = URI.create(weatherUrl
                    + "?lat=" + fmt(lat)
                    + "&lon=" + fmt(lon)
                    + "&appid=" + enc(apiKey)
                    + "&units=metric");
            if (log.isDebugEnabled()) {
                log.debug("Weather request uri='{}' apiKey='{}'", weatherUri, mask(apiKey));
            }

            var weatherRes = send(weatherUri);
            var node = om.readTree(weatherRes);
            var result = mapToSdkResponse(node);

            long ms = Duration.between(start, Instant.now()).toMillis();
            log.info("Fetch current weather finished city='{}' name='{}' temp={}C durationMs={}",
                    city, result.name(), result.temperature().temp(), ms);

            return result;
        } catch (WeatherSdkException e) {
            log.error("WeatherSdkException city='{}' message='{}'", city, e.getMessage());
            throw e;
        } catch (IOException e) {
            log.error("IO error city='{}' error='{}'", city, e.toString());
            throw new WeatherSdkException("I/O error: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("Interrupted city='{}'", city);
            throw new WeatherSdkException("Interrupted", e);
        } catch (Exception e) {
            log.error("Unexpected error city='{}' error='{}'", city, e.toString());
            throw new WeatherSdkException("Unexpected error: " + e.getMessage(), e);
        } finally {
            MDC.remove("requestId");
        }
    }

    /**
     * Sends a blocking HTTP GET request and validates the response.
     *
     * @param uri target URI
     * @return the response body as a string
     * @throws IOException           if network or I/O errors occur
     * @throws InterruptedException  if the request is interrupted
     * @throws WeatherSdkException   if the API responds with an error status
     */
    private String send(URI uri) throws IOException, InterruptedException, WeatherSdkException {
        var req = HttpRequest.newBuilder(uri).GET().timeout(Duration.ofSeconds(10)).build();
        var resp = http.send(req, HttpResponse.BodyHandlers.ofString());

        int s = resp.statusCode();
        String body = resp.body();
        String snippet = (body == null) ? "" : body.substring(0, Math.min(body.length(), 200));

        if (s == 200) {
            if (log.isDebugEnabled()) {
                log.debug("HTTP 200 uri='{}' bodySnippet='{}'", uri, snippet);
            }
            return body;
        }

        String rlLimit = resp.headers().firstValue("x-ratelimit-limit").orElse(null);
        String rlRemain = resp.headers().firstValue("x-ratelimit-remaining").orElse(null);
        String rlReset = resp.headers().firstValue("x-ratelimit-reset").orElse(null);

        log.warn("HTTP error status={} uri='{}' snippet='{}' rateLimit(limit={}, remaining={}, reset={})",
                s, uri, snippet, rlLimit, rlRemain, rlReset);

        if (s == 401 || s == 403) throw new ApiErrorException("Auth error (bad API key)");
        if (s == 404) throw new NotFoundException("Resource not found");
        if (s == 429) throw new RateLimitException("Rate limited by OpenWeather");
        throw new ApiErrorException("HTTP " + s + ": " + snippet);
    }

    /**
     * URL-encodes the given string using UTF-8.
     *
     * @param s raw input string
     * @return encoded string
     */
    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    /**
     * Formats decimal numbers (lat/lon) deterministically for query params:
     * dot as decimal separator, up to 6 fractional digits, no trailing zeros, no exponent.
     *
     * @param v double value
     * @return normalized string representation
     */
    private static String fmt(double v) {
        return new BigDecimal(String.format(Locale.ROOT, "%.6f", v))
                .stripTrailingZeros()
                .toPlainString();
    }

    /**
     * Maps the OpenWeather JSON response into the SDK’s {@link WeatherResponse} model.
     *
     * @param n JSON node representing the OpenWeather response
     * @return a populated {@link WeatherResponse}
     */
    private static WeatherResponse mapToSdkResponse(JsonNode n) {
        String main = n.path("weather").isArray() && !n.path("weather").isEmpty()
                ? n.path("weather").get(0).path("main").asText()
                : null;
        String desc = n.path("weather").isArray() && !n.path("weather").isEmpty()
                ? n.path("weather").get(0).path("description").asText()
                : null;
        double temp = n.path("main").path("temp").asDouble();
        double feels = n.path("main").path("feels_like").asDouble();
        int visibility = n.path("visibility").asInt(0);
        double speed = n.path("wind").path("speed").asDouble();
        long dt = n.path("dt").asLong();
        long sunrise = n.path("sys").path("sunrise").asLong();
        long sunset = n.path("sys").path("sunset").asLong();
        int tz = n.path("timezone").asInt(0);
        String name = n.path("name").asText(null);

        return new WeatherResponse(
                new WeatherResponse.Weather(main, desc),
                new WeatherResponse.Temperature(temp, feels),
                visibility,
                new WeatherResponse.Wind(speed),
                dt,
                new WeatherResponse.Sys(sunrise, sunset),
                tz,
                name
        );
    }
}
