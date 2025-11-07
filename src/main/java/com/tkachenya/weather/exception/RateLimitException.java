package com.tkachenya.weather.exception;

/**
 * Indicates that the remote weather provider has rate-limited
 * further requests due to exceeding the allowed quota.
 */
public class RateLimitException extends WeatherSdkException {

    /**
     * Creates a new {@code RateLimitException} with the specified message.
     *
     * @param message descriptive error message
     */
    public RateLimitException(String message) {
        super(message);
    }
}
