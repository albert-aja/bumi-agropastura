package com.bumi.agropastura.weather;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

@Configuration
public class WeatherConfig {

    @Bean
    public WeatherProvider openMeteoWeatherProvider(
            @Value("${bumi.weather.open-meteo.base-url:https://api.open-meteo.com/v1/forecast}") String baseUrl,
            @Value("${bumi.weather.open-meteo.api-key:}") String apiKey) {
        return new OpenMeteoWeatherProvider(baseUrl, apiKey, Duration.ofSeconds(5), Duration.ofSeconds(10));
    }
}
