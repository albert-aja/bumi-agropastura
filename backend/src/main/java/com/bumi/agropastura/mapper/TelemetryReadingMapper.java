package com.bumi.agropastura.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.bumi.agropastura.entity.TelemetryReading;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;

public interface TelemetryReadingMapper extends BaseMapper<TelemetryReading> {

    /** Returns 1 when inserted, 0 when (device_id, channel, ts, seq) already exists (a resent reading). */
    @Insert("""
            insert into telemetry_readings (farm_id, device_id, channel, ts, seq, value, raw_value, unit, source, quality, reject_reason)
            values (#{r.farmId}, #{r.deviceId}, #{r.channel}, #{r.ts}, #{r.seq}, #{r.value}, #{r.rawValue}, #{r.unit},
                    #{r.source}, #{r.quality}, #{r.rejectReason})
            on conflict (device_id, channel, ts, seq) do nothing""")
    int insertIgnoringDuplicate(@Param("r") TelemetryReading r);
}
