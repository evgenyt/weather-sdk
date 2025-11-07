package com.tkachenya.weather;

import com.tkachenya.weather.dto.WeatherResponse;
import com.tkachenya.weather.exception.NotFoundException;
import com.tkachenya.weather.provider.WeatherProvider;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class DefaultWeatherClientIT {

    static final class StubProvider implements WeatherProvider {
        final AtomicInteger calls = new AtomicInteger();
        WeatherResponse next;
        RuntimeException toThrow;

        @Override
        public WeatherResponse getCurrentWeather(String city) {
            if (toThrow != null) throw toThrow;
            calls.incrementAndGet();
            return next;
        }
    }

    @Test
    void getCurrentWeather_cachesWithinFreshnessWindow() throws Exception {
        DefaultWeatherClient client = new DefaultWeatherClient("key", WeatherMode.ON_DEMAND);

        StubProvider stub = new StubProvider();
        stub.next = new WeatherResponse(
                new WeatherResponse.Weather("Clear", "clear sky"),
                new WeatherResponse.Temperature(20.0, 19.0),
                10000,
                new WeatherResponse.Wind(3.5),
                System.currentTimeMillis() / 1000L,
                new WeatherResponse.Sys(0, 0),
                0,
                "Amsterdam"
        );
        setField(client, "api", stub); // инъекция провайдера

        var r1 = client.getCurrentWeather("Amsterdam");
        var r2 = client.getCurrentWeather("Amsterdam");

        assertEquals(1, stub.calls.get(), "provider should be called only once for cached city");
        assertEquals(r1, r2);
    }

    @Test
    void normalizeCity_rejectsEmptyAndNull() throws Exception {
        DefaultWeatherClient client = new DefaultWeatherClient("k", WeatherMode.ON_DEMAND);
        assertThrows(NullPointerException.class, () -> client.getCurrentWeather(null));
        assertThrows(NotFoundException.class, () -> client.getCurrentWeather("   "));
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        Field f = target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        f.set(target, value);
    }
}
