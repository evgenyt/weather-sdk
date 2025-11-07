package com.tkachenya;

import com.tkachenya.weather.WeatherClient;
import com.tkachenya.weather.WeatherMode;
import com.tkachenya.weather.WeatherSdk;

public class Main {
    public static void main(String[] args) throws Exception {
        String key = "506eea3e85db7d9b5fa5b2d3fae36770"; //System.getenv("OPENWEATHER_API_KEY");

        try (WeatherClient client = WeatherSdk.get(key, WeatherMode.POLLING)) {
            System.out.println(client.getCurrentWeather("Amsterdam"));
        }

        WeatherSdk.shutdown();
    }
}
