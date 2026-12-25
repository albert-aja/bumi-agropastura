package com.bumi.agropastura.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.bumi.agropastura.entity.TelemetryReading;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface TelemetryReadingMapper extends BaseMapper<TelemetryReading> {

    /**
     * One multi-row insert (11 parameters a row; Postgres takes at most 65535 a statement). Rows whose
     * (device_id, channel, ts, seq) already exists, in the table or earlier in the list, are skipped.
     *
     * @return number of rows inserted
     */
    @Insert("""
            <script>
            insert into telemetry_readings (farm_id, device_id, channel, ts, seq, value, raw_value, unit, source, quality, reject_reason)
            values
            <foreach collection="rows" item="r" separator=",">
                (#{r.farmId}, #{r.deviceId}, #{r.channel}, #{r.ts}, #{r.seq}, #{r.value}, #{r.rawValue}, #{r.unit},
                 #{r.source}, #{r.quality}, #{r.rejectReason})
            </foreach>
            on conflict (device_id, channel, ts, seq) do nothing
            </script>""")
    int insertIgnoringDuplicates(@Param("rows") List<TelemetryReading> rows);
}
