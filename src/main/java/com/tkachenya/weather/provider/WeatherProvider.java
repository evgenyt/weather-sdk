package com.tkachenya.weather.provider;

import com.tkachenya.weather.dto.WeatherResponse;
import com.tkachenya.weather.exception.WeatherSdkException;

/**
 * Abstraction for a weather data source such as OpenWeather or any other API provider.
 * <p>
 * Implementations define how weather data is fetched and converted
 * into the SDK’s {@link WeatherResponse} format.
 */
public interface WeatherProvider {

    /**
     * Retrieves the current weather for the specified city.
     *
     * @param city target city name (non-null and non-empty)
     * @return a {@link WeatherResponse} containing current weather details
     * @throws WeatherSdkException if the request or response processing fails
     */
    WeatherResponse getCurrentWeather(String city) throws WeatherSdkException;
}
