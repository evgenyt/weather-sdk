# Weather SDK (Java)

A lightweight, production-ready SDK for accessing **OpenWeather** current weather data by city name.  
The SDK provides **a simple API**, **robust error handling**, **in-memory caching** (LRU up to 10 cities, 10-minute freshness), and two modes of operation: **ON_DEMAND** and **POLLING**.

> Tech stack: **Java 21**, Gradle, SLF4J, Logback, Jackson.

---

## Features

- **Simple API**: `WeatherSdk.get(apiKey, mode)` → `WeatherClient.getCurrentWeather(city)`
- **Two modes**:
    - `ON_DEMAND`: fetches on demand; uses cache if still fresh
    - `POLLING`: background refresher keeps cache warm for instant reads
- **Caching**: LRU up to **10** cities; freshness window **10 minutes**
- **Error handling** with domain exceptions (`WeatherSdkException`, `NotFoundException`, `RateLimitException`, `ApiErrorException`)
- **Singleton per API key**: identical keys share one client; `WeatherSdk.delete(key)` removes it
- **Modes**: each key is bound to a single mode
- **Clean shutdown**: `client.close()` or global `WeatherSdk.shutdown()`
- **JSON response**: returns serialized weather data as a JSON string, ready for REST or logging output

---

## Requirements

- **Java 21**
- Internet connection to OpenWeather endpoints
- **OpenWeather API key** → [https://openweathermap.org/api](https://openweathermap.org/api)

---

## Installation & Build

```bash
git clone https://github.com/evgenyt/weather-sdk.git
cd weather-sdk
./gradlew clean build
```

Artifacts:
- Classes: `build/classes/java/main`
- JAR: `build/libs/weather-sdk-*.jar`

Logging is configured via **SLF4J + Logback** (`src/main/resources/logback.xml`).

---

## Quick Start

### ON_DEMAND mode

```java
import com.tkachenya.weather.*;

public class Example {
    public static void main(String[] args) throws Exception {
        String apiKey = System.getenv("OPENWEATHER_API_KEY");

        try (WeatherClient client = WeatherSdk.get(apiKey, WeatherMode.ON_DEMAND)) {
            String json = client.getCurrentWeather("Amsterdam");
            System.out.println(json); // prints JSON payload
        }

        WeatherSdk.shutdown();
    }
}
```

### POLLING mode

```java
import com.tkachenya.weather.*;

public class ExamplePolling {
    public static void main(String[] args) throws Exception {
        String apiKey = System.getenv("OPENWEATHER_API_KEY");

        try (WeatherClient client = WeatherSdk.get(apiKey, WeatherMode.POLLING)) {
            String ams = client.getCurrentWeather("Amsterdam");
            System.out.println(ams);

            // later (after cache refresh by PollingService)
            String ams2 = client.getCurrentWeather("Amsterdam");
            System.out.println(ams2);
        }

        WeatherSdk.shutdown();
    }
}
```

---

## API Reference

### Entry point

```java
public final class WeatherSdk implements AutoCloseable {
    static WeatherClient get(String apiKey, WeatherMode mode);
    static void delete(String apiKey);
    static void shutdown();
    @Override void close();
}
```

### Client interface

```java
public interface WeatherClient extends AutoCloseable {
    /**
     * Returns current weather for the given city as a JSON string.
     */
    String getCurrentWeather(String city) throws WeatherSdkException;

    WeatherMode getMode();
    @Override void close();
}
```

---

## Example JSON Response

```json
{
  "weather": { "main": "Clouds", "description": "scattered clouds" },
  "temperature": { "temp": 269.6, "feels_like": 267.57 },
  "visibility": 10000,
  "wind": { "speed": 1.38 },
  "datetime": 1675744800,
  "sys": { "sunrise": 1675751262, "sunset": 1675787560 },
  "timezone": 3600,
  "name": "Zocca"
}
```

Returned string is a compact, UTF-8 JSON document matching the schema above.  
If you prefer structured access, simply deserialize with Jackson:

```java
WeatherResponse dto = new ObjectMapper()
        .readValue(json, WeatherResponse.class);
```

---

## Caching & Freshness

- Up to **10** cities stored in memory (LRU)
- Cached data valid for **10 minutes**
- Background polling (in `POLLING` mode) automatically refreshes entries
- City names are case-insensitive

---

## Error Handling

The SDK throws descriptive domain exceptions:

| Exception | Meaning |
|------------|----------|
| `WeatherSdkException` | generic SDK or serialization failure |
| `NotFoundException` | invalid or unknown city |
| `RateLimitException` | OpenWeather rate limit exceeded |
| `ApiErrorException` | non-200 HTTP response |

Example:

```java
try {
    String json = client.getCurrentWeather("Amsterdam");
} catch (NotFoundException e) {
    // city not found
} catch (RateLimitException e) {
    // rate limit exceeded
} catch (WeatherSdkException e) {
    // other SDK or JSON serialization errors
}
```

---

## Thread Safety

- `WeatherSdk` registry uses `ConcurrentHashMap`
- Multiple concurrent readers supported
- Polling threads terminated by `close()` or `WeatherSdk.shutdown()`

---

## Logging

- **SLF4J + Logback**
- Default config in `src/main/resources/logback.xml`
- Per-class log levels customizable

---

## Limitations

- Only supports **current weather**
- Cache not persisted between runs
- Metric units assumed (extendible)
- Uses first match from OpenWeather geocoding

---

## Roadmap

- Custom polling interval & cache size
- Pluggable providers
- Retry/backoff policies
- Maven Central publication
