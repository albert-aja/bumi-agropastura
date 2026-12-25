package com.bumi.agropastura.platform;

import com.bumi.agropastura.platform.jobs.JobQueue;
import com.bumi.agropastura.platform.jobs.JobRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

/**
 * Re-runs what depends on one irrigation line's day. hydraulics.line and water_balance@2 split the clog/leak check
 * between them from the same inputs (logged events and line telemetry), so a change of either input re-runs both sides.
 */
@Service
@RequiredArgsConstructor
public class LineRecalcService {

    private static final String LINE_MODULE = "hydraulics.line";

    private final JdbcTemplate jdbc;
    private final JobQueue queue;
    private final ConfigResolver configs;
    private final Clock clock;

    /**
     * A daily flow or pressure feature of the line was written (the registry queues hydraulics.line itself): water is
     * re-run for zones that irrigated from the line, have a zone meter value that day and were already calculated.
     */
    public void telemetryChanged(UUID farmId, UUID lineId, LocalDate date) {
        if (configs.resolveForFarm("water_balance", date, farmId).getModuleVersion() != 2) return;
        for (UUID zone : jdbc.queryForList("""
                select distinct e.zone_id from irrigation_events e join farms f on f.id = e.farm_id
                cross join (select ?::date as day) x
                where e.farm_id = ? and e.irrigation_line_id = ? and not e.is_voided
                  and (e.event_date = x.day or e.event_date = x.day - 1 and e.started_at is not null
                       and e.started_at + e.duration_min * interval '1 minute' > x.day::timestamp at time zone f.timezone)
                  and exists (select 1 from telemetry_features t where t.farm_id = e.farm_id and t.subject_type = 'zone'
                              and t.subject_id = e.zone_id and t.channel in ('flow_l_min', 'volume_l')
                              and t.period_type = 'day' and t.is_current and t.expected_count > 0
                              and t.period_start = x.day::timestamp at time zone f.timezone)
                  and (exists (select 1 from calculation_runs r where r.zone_id = e.zone_id
                               and r.module = 'water_balance' and r.calc_date = x.day)
                       or exists (select 1 from calc_jobs j where j.module_key = 'water_balance' and j.subject_type = 'zone'
                                  and j.subject_id = e.zone_id and j.period_date = x.day
                                  and j.status in ('pending', 'running')))
                order by 1""", UUID.class, Date.valueOf(date), farmId, lineId)) {
            queue.enqueue(new JobRequest(farmId, "water_balance", "zone", zone, date, date, "late_data"));
        }
    }

    /** An irrigation was logged: the line's day (and the next one, when it runs past midnight) is judged again. */
    public void eventSaved(UUID farmId, ZoneId tz, UUID lineId, LocalDate date, Instant endsAt) {
        LocalDate last = endsAt == null ? date : endsAt.minusNanos(1).atZone(tz).toLocalDate();
        for (LocalDate d = date; !d.isAfter(last); d = d.plusDays(1)) {
            Instant from = d.atStartOfDay(tz).toInstant();
            if (!from.isBefore(clock.instant()) || !hasFlowMeter(farmId, lineId, from, d.plusDays(1).atStartOfDay(tz).toInstant()))
                continue;
            queue.enqueue(new JobRequest(farmId, LINE_MODULE, "irrigation_line", lineId, d, d, "late_data"));
            telemetryChanged(farmId, lineId, d);
        }
    }

    private boolean hasFlowMeter(UUID farmId, UUID lineId, Instant from, Instant to) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists (select 1 from device_attachments a join devices d on d.id = a.device_id
                               join device_type_versions v on v.id = d.device_type_version_id
                               cross join lateral jsonb_array_elements(v.channels) ch
                               where a.farm_id = ? and a.target_type = 'irrigation_line' and a.target_id = ?
                                 and a.valid_during && tstzrange(?, ?) and ch->>'channel' = 'flow_l_min')""",
                Boolean.class, farmId, lineId, Timestamp.from(from), Timestamp.from(to)));
    }
}
