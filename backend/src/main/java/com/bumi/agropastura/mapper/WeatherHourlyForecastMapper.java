package com.bumi.agropastura.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.bumi.agropastura.entity.WeatherHourlyForecast;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;

import java.time.OffsetDateTime;
import java.util.UUID;

public interface WeatherHourlyForecastMapper extends BaseMapper<WeatherHourlyForecast> {

    /** The latest fetch wins; a value the provider no longer sends becomes null again. */
    @Insert("""
            insert into weather_hourly_forecasts (id, farm_id, provider, forecast_hour, fetched_at,
                rain_mm, rain_prob_pct, wind_kmh)
            values (#{id}, #{farmId}, #{provider}, #{forecastHour}, #{fetchedAt},
                #{rainMm}, #{rainProbPct}, #{windKmh})
            on conflict (farm_id, forecast_hour) do update set
                provider = excluded.provider, fetched_at = excluded.fetched_at,
                rain_mm = excluded.rain_mm, rain_prob_pct = excluded.rain_prob_pct,
                wind_kmh = excluded.wind_kmh, updated_at = now()
            """)
    void upsert(WeatherHourlyForecast hour);

    @Delete("delete from weather_hourly_forecasts where farm_id = #{farmId} and forecast_hour < #{cutoff}")
    void deleteBefore(@Param("farmId") UUID farmId, @Param("cutoff") OffsetDateTime cutoff);
}
