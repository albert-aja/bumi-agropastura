package com.bumi.agropastura.fire;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
class FireConfig {

    @Bean
    RainHistoryClient openMeteoRainClient(
            @Value("${bumi.weather.open-meteo.base-url:https://api.open-meteo.com/v1/forecast}") String baseUrl,
            @Value("${bumi.weather.open-meteo.api-key:}") String apiKey, Clock clock) {
        return new OpenMeteoRainClient(baseUrl, apiKey, clock);
    }

    @Bean
    FirmsClient firmsClient(
            @Value("${bumi.fire.firms.base-url:https://firms.modaps.eosdis.nasa.gov}") String baseUrl,
            @Value("${bumi.fire.firms.map-key:}") String mapKey) {
        return new HttpFirmsClient(baseUrl, mapKey);
    }

    @Bean
    FireWeatherClient openMeteoFireWeatherClient(
            @Value("${bumi.weather.open-meteo.base-url:https://api.open-meteo.com/v1/forecast}") String baseUrl,
            @Value("${bumi.weather.open-meteo.api-key:}") String apiKey, Clock clock) {
        return new OpenMeteoFireWeatherClient(baseUrl, apiKey, clock);
    }
}
