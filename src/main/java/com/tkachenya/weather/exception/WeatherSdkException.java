package com.tkachenya.weather.exception;

/**
 * Base exception type for all runtime failures within the Weather SDK.
 * <p>
 * Used to wrap checked or provider-specific errors such as network,
 * parsing, or API-related issues.
 */
public class WeatherSdkException extends Exception {

    /**
     * Creates a new exception with the given message.
     *
     * @param message descriptive error message
     */
    public WeatherSdkException(String message) {
        super(message);
    }

    /**
     * Creates a new exception with the given message and root cause.
     *
     * @param message descriptive error message
     * @param cause   the underlying cause of this exception
     */
    public WeatherSdkException(String message, Throwable cause) {
        super(message, cause);
    }
}
