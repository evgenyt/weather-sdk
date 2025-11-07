package com.tkachenya.weather;

/**
 * Defines the operational mode of a {@link WeatherClient}.
 * <ul>
 *   <li>{@link #ON_DEMAND} — fetch weather data only when explicitly requested.</li>
 *   <li>{@link #POLLING} — periodically refresh cached data in the background.</li>
 * </ul>
 */
public enum WeatherMode {

    /** Fetches weather data on each request without background updates. */
    ON_DEMAND,

    /** Periodically updates cached weather data using a background poller. */
    POLLING
}
