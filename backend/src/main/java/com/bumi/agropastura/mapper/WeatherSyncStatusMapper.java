package com.bumi.agropastura.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.bumi.agropastura.entity.WeatherSyncStatus;
import org.apache.ibatis.annotations.Insert;

public interface WeatherSyncStatusMapper extends BaseMapper<WeatherSyncStatus> {

    /** A null fetch time or actuals date keeps the stored one; status and error are always replaced. */
    @Insert("""
            insert into weather_sync_status (farm_id, provider, last_fetched_at, last_actuals_date, last_status,
                last_error)
            values (#{farmId}, #{provider}, #{lastFetchedAt}, #{lastActualsDate}, #{lastStatus}, #{lastError})
            on conflict (farm_id) do update set
                provider = excluded.provider,
                last_fetched_at = coalesce(excluded.last_fetched_at, weather_sync_status.last_fetched_at),
                last_actuals_date = coalesce(excluded.last_actuals_date, weather_sync_status.last_actuals_date),
                last_status = excluded.last_status, last_error = excluded.last_error, updated_at = now()
            """)
    void upsert(WeatherSyncStatus status);
}
