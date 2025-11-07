package com.tkachenya.weather.provider;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.tkachenya.weather.dto.WeatherResponse;
import com.tkachenya.weather.exception.ApiErrorException;
import com.tkachenya.weather.exception.NotFoundException;
import com.tkachenya.weather.exception.RateLimitException;
import org.junit.jupiter.api.*;

import java.net.http.HttpClient;
import java.time.Duration;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.junit.jupiter.api.Assertions.*;

class OpenWeatherProviderTest {

    private static WireMockServer wm;
    private OpenWeatherProvider provider;
    private String base;
    private String geoUrl;
    private String weatherUrl;

    @BeforeAll
    static void startWiremock() {
        wm = new WireMockServer(0); // random free port
        wm.start();
        configureFor("localhost", wm.port());
    }

    @AfterAll
    static void stopWiremock() {
        if (wm != null) wm.stop();
    }

    @BeforeEach
    void setup() {
        wm.resetAll();
        base = "http://localhost:" + wm.port();
        geoUrl = base + "/geo/1.0/direct";
        weatherUrl = base + "/data/2.5/weather";

        provider = new OpenWeatherProvider(
                "TEST_KEY",
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build(),
                geoUrl,
                weatherUrl,
                new ObjectMapper()
        );
    }

    @Test
    void happyPath_returnsMappedWeather() throws Exception {
        // 1) Geocoding
        stubFor(get(urlPathEqualTo("/geo/1.0/direct"))
                .withQueryParam("q", equalTo("Amsterdam"))
                .withQueryParam("limit", equalTo("1"))
                .withQueryParam("appid", equalTo("TEST_KEY"))
                .willReturn(okJson("""
                    [
                      {"name":"Amsterdam","lat":52.374,"lon":4.8897}
                    ]
                """)));

        // 2) Weather (lat/lon format is normalized by the provider)
        stubFor(get(urlPathEqualTo("/data/2.5/weather"))
                .withQueryParam("lat", matching("52\\.374(?:0+)?"))
                .withQueryParam("lon", matching("4\\.8897(?:0+)?"))
                .withQueryParam("appid", equalTo("TEST_KEY"))
                .withQueryParam("units", equalTo("metric"))
                .willReturn(okJson("""
                    {
                      "weather":[{"main":"Clouds","description":"scattered clouds"}],
                      "main":{"temp":18.5,"feels_like":17.0},
                      "visibility":10000,
                      "wind":{"speed":3.6},
                      "dt":1675744800,
                      "sys":{"sunrise":1675751262,"sunset":1675787560},
                      "timezone":3600,
                      "name":"Amsterdam"
                    }
                """)));

        WeatherResponse r = provider.getCurrentWeather("Amsterdam");

        assertEquals("Amsterdam", r.name());
        assertEquals("Clouds", r.weather().main());
        assertEquals("scattered clouds", r.weather().description());
        assertEquals(18.5, r.temperature().temp(), 1e-6);
        assertEquals(3.6, r.wind().speed(), 1e-6);
        assertEquals(10000, r.visibility());
        assertEquals(1675744800L, r.datetime());
        assertEquals(3600, r.timezone());
    }

    @Test
    void geocodingEmpty_throwsNotFound() {
        stubFor(get(urlPathEqualTo("/geo/1.0/direct"))
                .withQueryParam("q", equalTo("NowhereCity"))
                .withQueryParam("limit", equalTo("1"))
                .withQueryParam("appid", equalTo("TEST_KEY"))
                .willReturn(okJson("[]")));

        assertThrows(NotFoundException.class, () -> provider.getCurrentWeather("NowhereCity"));
    }

    @Test
    void weather404_throwsNotFound() {
        stubFor(get(urlPathEqualTo("/geo/1.0/direct"))
                .withQueryParam("q", equalTo("X"))
                .withQueryParam("limit", equalTo("1"))
                .withQueryParam("appid", equalTo("TEST_KEY"))
                .willReturn(okJson("""
                    [{"name":"X","lat":10.0,"lon":20.0}]
                """)));

        stubFor(get(urlPathEqualTo("/data/2.5/weather"))
                .withQueryParam("lat", matching("10(?:\\.0+)?"))
                .withQueryParam("lon", matching("20(?:\\.0+)?"))
                .withQueryParam("appid", equalTo("TEST_KEY"))
                .withQueryParam("units", equalTo("metric"))
                .willReturn(aResponse().withStatus(404).withBody("not found")));

        assertThrows(NotFoundException.class, () -> provider.getCurrentWeather("X"));
    }

    @Test
    void authErrors_401_403_throwApiErrorException() {
        // 401 on geocoding
        stubFor(get(urlPathEqualTo("/geo/1.0/direct"))
                .withQueryParam("q", equalTo("X"))
                .withQueryParam("limit", equalTo("1"))
                .withQueryParam("appid", equalTo("TEST_KEY"))
                .willReturn(aResponse().withStatus(401).withBody("bad key")));

        assertThrows(ApiErrorException.class, () -> provider.getCurrentWeather("X"));

        // 403 on weather
        wm.resetAll();
        stubFor(get(urlPathEqualTo("/geo/1.0/direct"))
                .withQueryParam("q", equalTo("X"))
                .withQueryParam("limit", equalTo("1"))
                .withQueryParam("appid", equalTo("TEST_KEY"))
                .willReturn(okJson("""
                    [{"name":"X","lat":1.0,"lon":2.0}]
                """)));
        stubFor(get(urlPathEqualTo("/data/2.5/weather"))
                .withQueryParam("lat", matching("1(?:\\.0+)?"))
                .withQueryParam("lon", matching("2(?:\\.0+)?"))
                .withQueryParam("appid", equalTo("TEST_KEY"))
                .withQueryParam("units", equalTo("metric"))
                .willReturn(aResponse().withStatus(403).withBody("forbidden")));

        assertThrows(ApiErrorException.class, () -> provider.getCurrentWeather("X"));
    }

    @Test
    void rateLimit_429_throwsRateLimitException() {
        stubFor(get(urlPathEqualTo("/geo/1.0/direct"))
                .withQueryParam("q", equalTo("X"))
                .withQueryParam("limit", equalTo("1"))
                .withQueryParam("appid", equalTo("TEST_KEY"))
                .willReturn(okJson("""
                    [{"name":"X","lat":10.0,"lon":20.0}]
                """)));
        stubFor(get(urlPathEqualTo("/data/2.5/weather"))
                .withQueryParam("lat", matching("10(?:\\.0+)?"))
                .withQueryParam("lon", matching("20(?:\\.0+)?"))
                .withQueryParam("appid", equalTo("TEST_KEY"))
                .withQueryParam("units", equalTo("metric"))
                .willReturn(aResponse().withStatus(429).withBody("too many")));

        assertThrows(RateLimitException.class, () -> provider.getCurrentWeather("X"));
    }

    @Test
    void http500_mapsToApiErrorException() {
        stubFor(get(urlPathEqualTo("/geo/1.0/direct"))
                .withQueryParam("q", equalTo("X"))
                .withQueryParam("limit", equalTo("1"))
                .withQueryParam("appid", equalTo("TEST_KEY"))
                .willReturn(okJson("""
                    [{"name":"X","lat":10.0,"lon":20.0}]
                """)));
        stubFor(get(urlPathEqualTo("/data/2.5/weather"))
                .withQueryParam("lat", matching("10(?:\\.0+)?"))
                .withQueryParam("lon", matching("20(?:\\.0+)?"))
                .withQueryParam("appid", equalTo("TEST_KEY"))
                .withQueryParam("units", equalTo("metric"))
                .willReturn(aResponse().withStatus(500).withBody("oops")));

        assertThrows(ApiErrorException.class, () -> provider.getCurrentWeather("X"));
    }
}
