package com.tkachenya.weather.dto;

/**
 * Immutable data transfer object representing the current weather conditions.
 * <p>
 * Mirrors key fields from the OpenWeather API response and provides
 * structured access to temperature, wind, and system information.
 */
public record WeatherResponse(
        Weather weather,
        Temperature temperature,
        int visibility,
        Wind wind,
        long datetime,
        Sys sys,
        int timezone,
        String name
) {
    /**
     * Weather summary including condition and description.
     */
    public record Weather(String main, String description) {}

    /**
     * Temperature information in degrees Celsius.
     */
    public record Temperature(double temp, double feels_like) {}

    /**
     * Wind characteristics (speed in meters per second).
     */
    public record Wind(double speed) {}

    /**
     * System data such as sunrise and sunset timestamps (UTC seconds).
     */
    public record Sys(long sunrise, long sunset) {}
}
