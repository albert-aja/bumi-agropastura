package com.bumi.agropastura.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.bumi.agropastura.entity.WeatherForecast;
import org.apache.ibatis.annotations.Insert;

public interface WeatherForecastMapper extends BaseMapper<WeatherForecast> {

    /** The latest fetch wins; a value the provider no longer sends becomes null again. */
    @Insert("""
            insert into weather_forecasts (id, farm_id, provider, forecast_date, fetched_at, rain_mm, rain_prob_pct,
                temp_max_c, temp_min_c, rh_mean_pct, wind_max_kmh, et0_fao_mm, weather_code)
            values (#{id}, #{farmId}, #{provider}, #{forecastDate}, #{fetchedAt}, #{rainMm}, #{rainProbPct},
                #{tempMaxC}, #{tempMinC}, #{rhMeanPct}, #{windMaxKmh}, #{et0FaoMm}, #{weatherCode})
            on conflict (farm_id, forecast_date) do update set
                provider = excluded.provider, fetched_at = excluded.fetched_at, rain_mm = excluded.rain_mm,
                rain_prob_pct = excluded.rain_prob_pct, temp_max_c = excluded.temp_max_c,
                temp_min_c = excluded.temp_min_c, rh_mean_pct = excluded.rh_mean_pct,
                wind_max_kmh = excluded.wind_max_kmh, et0_fao_mm = excluded.et0_fao_mm,
                weather_code = excluded.weather_code, updated_at = now()
            """)
    void upsert(WeatherForecast day);
}
