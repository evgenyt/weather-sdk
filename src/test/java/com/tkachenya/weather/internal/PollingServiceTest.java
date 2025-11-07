package com.tkachenya.weather.internal;

import com.tkachenya.weather.dto.WeatherResponse;
import com.tkachenya.weather.exception.RateLimitException;
import com.tkachenya.weather.provider.WeatherProvider;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PollingServiceTest {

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

    @Test
    void runOnce_updatesAllCities_fromProvider() throws Exception {
        var cache = new WeatherCache(10, Duration.ofMinutes(10));
        var api = mock(WeatherProvider.class);

        cache.put("Amsterdam", sample("Amsterdam", 1, "old"));
        cache.put("Paris",     sample("Paris",     2, "old"));

        when(api.getCurrentWeather("amsterdam")).thenReturn(sample("Amsterdam", 21.5, "fresh-A"));
        when(api.getCurrentWeather("paris")).thenReturn(sample("Paris", 18.0, "fresh-P"));

        var poller = new PollingService(cache, api);

        // deterministic single tick
        poller.runOnceForTests();

        var a = cache.getIfFresh("Amsterdam");
        var p = cache.getIfFresh("Paris");
        assertNotNull(a);
        assertNotNull(p);
        assertEquals(21.5, a.temperature().temp(), 1e-6);
        assertEquals(18.0, p.temperature().temp(), 1e-6);

        verify(api, times(1)).getCurrentWeather("amsterdam");
        verify(api, times(1)).getCurrentWeather("paris");
    }

    @Test
    void runOnce_emptyCache_skipsCalls() {
        var cache = new WeatherCache(10, Duration.ofMinutes(10));
        var api = mock(WeatherProvider.class);
        var poller = new PollingService(cache, api);

        poller.runOnceForTests();

        verifyNoInteractions(api);
    }

    @Test
    void runOnce_rateLimit_onOneCity_doesNotBreakOthers() throws Exception {
        var cache = new WeatherCache(10, Duration.ofMinutes(10));
        var api = mock(WeatherProvider.class);

        cache.put("Rome",  sample("Rome",  1, "old"));
        cache.put("Milan", sample("Milan", 2, "old"));

        when(api.getCurrentWeather("rome")).thenThrow(new RateLimitException("RL"));
        when(api.getCurrentWeather("milan")).thenReturn(sample("Milan", 26.2, "fresh"));

        var poller = new PollingService(cache, api);
        poller.runOnceForTests();

        var m = cache.getIfFresh("milan");
        assertNotNull(m);
        assertEquals(26.2, m.temperature().temp(), 1e-6);

        verify(api, times(1)).getCurrentWeather("rome");
        verify(api, times(1)).getCurrentWeather("milan");
    }

    @Test
    void start_stop_idempotent_withoutFlakiness() {
        var cache = new WeatherCache(10, Duration.ofMinutes(10));
        var api = mock(WeatherProvider.class);
        var poller = new PollingService(cache, api, Duration.ZERO, Duration.ofMillis(50));

        assertTrue(poller.start());
        assertFalse(poller.start());

        assertTrue(poller.stop());
        assertFalse(poller.stop());
    }
}
