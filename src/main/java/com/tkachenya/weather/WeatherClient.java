package com.tkachenya.weather;

import com.tkachenya.weather.dto.WeatherResponse;

/**
 * Represents a client capable of retrieving current weather data
 * from a configured weather provider.
 * <p>
 * Implementations may cache results, poll in the background,
 * or perform direct on-demand API calls depending on the {@link WeatherMode}.
 */
public interface WeatherClient extends AutoCloseable {

    /**
     * Retrieves the current weather for the specified city.
     *
     * @param city the target city name; must be non-null and non-empty
     * @return a {@link WeatherResponse} containing current weather details
     * @throws Exception if the provider request fails or city is invalid
     */
    String getCurrentWeather(String city) throws Exception;

    /**
     * Returns the operational mode of this client.
     *
     * @return the {@link WeatherMode} (e.g. ON_DEMAND or POLLING)
     */
    WeatherMode getMode();
}
