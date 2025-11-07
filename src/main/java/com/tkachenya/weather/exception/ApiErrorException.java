package com.tkachenya.weather.exception;

/**
 * Represents an error returned directly by the weather provider API,
 * such as authentication failure or malformed request.
 */
public class ApiErrorException extends WeatherSdkException {

    /**
     * Creates a new {@code ApiErrorException} with the specified message.
     *
     * @param message descriptive error message
     */
    public ApiErrorException(String message) {
        super(message);
    }
}
