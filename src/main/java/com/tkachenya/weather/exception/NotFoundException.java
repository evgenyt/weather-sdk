package com.tkachenya.weather.exception;

/**
 * Thrown when a requested resource or city cannot be found
 * by the weather data provider.
 */
public class NotFoundException extends WeatherSdkException {

    /**
     * Creates a new {@code NotFoundException} with the specified message.
     *
     * @param message descriptive error message
     */
    public NotFoundException(String message) {
        super(message);
    }
}
