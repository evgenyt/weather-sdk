package com.tkachenya.weather;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tkachenya.weather.dto.WeatherResponse;
import com.tkachenya.weather.exception.NotFoundException;
import com.tkachenya.weather.exception.WeatherSdkException;
import com.tkachenya.weather.internal.PollingService;
import com.tkachenya.weather.internal.WeatherCache;
import com.tkachenya.weather.provider.WeatherProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DefaultWeatherClientTest {

    private static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules();

    private DefaultWeatherClient client;

    @AfterEach
    void tearDown() {
        if (client != null) {
            client.close();
        }
    }

    // ---- helpers ----

    /** Creates a sample domain object for assertions. */
    private static WeatherResponse sample(String city, double temp, String desc) {
        return new WeatherResponse(
                new WeatherResponse.Weather("Clouds", desc),
                new WeatherResponse.Temperature(temp, temp - 1),
                10000,
                new WeatherResponse.Wind(3.2),
                System.currentTimeMillis() / 1000,
                new WeatherResponse.Sys(1, 2),
                3600,
                city
        );
    }

    /** Parses JSON returned by the client back to a WeatherResponse. */
    private static WeatherResponse parse(String json) {
        try {
            return JSON.readValue(json, WeatherResponse.class);
        } catch (Exception e) {
            throw new AssertionError("Failed to parse JSON: " + e.getMessage(), e);
        }
    }

    // ---- tests ----

    @Test
    void cacheHit_returnsCached_withoutCallingApi() throws Exception {
        var cache   = new WeatherCache(10, DefaultWeatherClient.FRESHNESS);
        var api     = mock(WeatherProvider.class);

        // Put a ready record into the cache — simulating a previous call
        cache.put("Amsterdam", sample("Amsterdam", 21.0, "cached"));

        client = new DefaultWeatherClient("K", WeatherMode.ON_DEMAND, cache, api, null);

        var json = client.getCurrentWeather("Amsterdam");
        var r1   = parse(json);

        assertEquals("Amsterdam", r1.name());
        assertEquals(21.0, r1.temperature().temp(), 0.001);
        assertEquals("cached", r1.weather().description());

        // API should not be called
        verifyNoInteractions(api);
    }

    @Test
    void cacheMiss_callsApi_andPutsToCache() throws Exception {
        var cache   = new WeatherCache(10, DefaultWeatherClient.FRESHNESS);
        var api     = mock(WeatherProvider.class);

        when(api.getCurrentWeather("Amsterdam"))
                .thenReturn(sample("Amsterdam", 23.5, "fresh"));

        client = new DefaultWeatherClient("K", WeatherMode.ON_DEMAND, cache, api, null);

        var json = client.getCurrentWeather("Amsterdam");
        var r    = parse(json);

        assertEquals("Amsterdam", r.name());
        assertEquals(23.5, r.temperature().temp(), 0.001);
        assertEquals("fresh", r.weather().description());

        verify(api, times(1)).getCurrentWeather("Amsterdam");

        // Second call should use the cache without hitting the API
        var json2 = client.getCurrentWeather("Amsterdam");
        var r2    = parse(json2);

        assertEquals(23.5, r2.temperature().temp(), 0.001);
        verifyNoMoreInteractions(api);
    }

    @Test
    void emptyCity_throwsNotFoundException() {
        var cache   = new WeatherCache(10, DefaultWeatherClient.FRESHNESS);
        var api     = mock(WeatherProvider.class);

        client = new DefaultWeatherClient("K", WeatherMode.ON_DEMAND, cache, api, null);

        assertThrows(NotFoundException.class, () -> client.getCurrentWeather("   "));
        verifyNoInteractions(api);
    }

    @Test
    void closedClient_throwsIllegalState_onGet() {
        var cache   = new WeatherCache(10, DefaultWeatherClient.FRESHNESS);
        var api     = mock(WeatherProvider.class);

        client = new DefaultWeatherClient("K", WeatherMode.ON_DEMAND, cache, api, null);
        client.close();

        var ex = assertThrows(IllegalStateException.class, () -> client.getCurrentWeather("Paris"));
        assertTrue(ex.getMessage().toLowerCase().contains("closed"));
        verifyNoInteractions(api);
    }

    @Test
    void pollingMode_startsAndStopsPoller() throws Exception {
        var cache   = new WeatherCache(10, DefaultWeatherClient.FRESHNESS);
        var api     = mock(WeatherProvider.class);
        var poller  = mock(PollingService.class);

        // In POLLING mode, the constructor should start the poller
        client = new DefaultWeatherClient("K", WeatherMode.POLLING, cache, api, poller);

        // verify start() called once (constructor triggers start())
        verify(poller, times(1)).start();

        // on close(), stop() should be called
        client.close();
        verify(poller, times(1)).stop();

        // order: start -> stop
        InOrder inOrder = inOrder(poller);
        inOrder.verify(poller).start();
        inOrder.verify(poller).stop();
    }

    @Test
    void onDemandMode_doesNotInitializePoller() {
        var cache   = new WeatherCache(10, DefaultWeatherClient.FRESHNESS);
        var api     = mock(WeatherProvider.class);
        var poller  = mock(PollingService.class);

        client = new DefaultWeatherClient("K", WeatherMode.ON_DEMAND, cache, api, poller);

        // In ON_DEMAND mode, the poller should not be used
        verifyNoInteractions(poller);
        client.close();
        verifyNoInteractions(poller);
    }

    @Test
    void apiException_propagatesAsIs() throws Exception {
        var cache   = new WeatherCache(10, DefaultWeatherClient.FRESHNESS);
        var api     = mock(WeatherProvider.class);

        when(api.getCurrentWeather("Rome"))
                .thenThrow(new WeatherSdkException("boom"));

        client = new DefaultWeatherClient("K", WeatherMode.ON_DEMAND, cache, api, null);

        var ex = assertThrows(WeatherSdkException.class, () -> client.getCurrentWeather("Rome"));
        assertEquals("boom", ex.getMessage());
    }

    @Test
    void freshnessWindow_respected_cacheUsedWithin10Minutes() throws Exception {
        // Standard behavior: first call → API, second immediate call → cache hit.
        var cache   = new WeatherCache(10, DefaultWeatherClient.FRESHNESS);
        var api     = mock(WeatherProvider.class);

        when(api.getCurrentWeather("Berlin"))
                .thenReturn(sample("Berlin", 18.0, "fresh-1"));

        client = new DefaultWeatherClient("K", WeatherMode.ON_DEMAND, cache, api, null);

        var w1Json = client.getCurrentWeather("Berlin"); // API call
        var w1     = parse(w1Json);
        assertEquals(18.0, w1.temperature().temp(), 0.001);

        var w2Json = client.getCurrentWeather("Berlin"); // cache hit (fresh record)
        var w2     = parse(w2Json);
        assertEquals(18.0, w2.temperature().temp(), 0.001);

        verify(api, times(1)).getCurrentWeather("Berlin");
    }
}
