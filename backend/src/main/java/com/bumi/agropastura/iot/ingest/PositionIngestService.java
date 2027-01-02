package com.bumi.agropastura.iot.ingest;

import com.bumi.agropastura.entity.Device;
import com.bumi.agropastura.platform.ConfigResolver;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Validates and stores GPS fixes. A rejected fix is not stored; inserts are idempotent on (device, ts). */
@Service
@RequiredArgsConstructor
public class PositionIngestService {

    public static final Set<String> TRACKER_TYPES = Set.of("ANIMAL_COLLAR", "TRACTOR_TRACKER");

    private final JdbcTemplate jdbc;
    private final ConfigResolver configs;

    @Transactional(timeout = 30)
    public IngestResult ingest(Device d, List<PositionFix> fixes, Instant now) {
        String source = Boolean.TRUE.equals(d.getIsSimulated()) ? "simulated" : "iot_sensor";
        return ingestWithSource(d, fixes, now, source);
    }

    @Transactional(timeout = 30)
    public IngestResult ingestWithSource(Device d, List<PositionFix> fixes, Instant now, String source) {
        if (!"simulated".equals(source) && !"iot_sensor".equals(source)) {
            throw new IllegalArgumentException("invalid position source: " + source);
        }
        Map<String, Object> cfg = configs.resolveForFarm("telemetry_aggregation", LocalDate.ofInstant(now, ZoneOffset.UTC), d.getFarmId()).getConfig();
        int maxBatch = ((Number) cfg.get("max_batch")).intValue();
        Instant latestAllowed = now.plusSeconds(((Number) cfg.get("future_skew_min")).longValue() * 60);
        if (fixes == null || fixes.isEmpty() || fixes.size() > maxBatch) {
            throw new IllegalArgumentException("batch must contain 1.." + maxBatch + " positions");
        }
        boolean tracker = TRACKER_TYPES.contains(jdbc.queryForObject("select t.code from device_type_versions v"
                + " join device_types t on t.id = v.device_type_id where v.id = ?", String.class, d.getDeviceTypeVersionId()));

        int accepted = 0, duplicates = 0;
        List<IngestResult.Rejection> rejected = new ArrayList<>();
        for (int i = 0; i < fixes.size(); i++) {
            PositionFix f = fixes.get(i);
            String reason = reason(d, tracker, f, latestAllowed);
            if (reason != null) {
                rejected.add(new IngestResult.Rejection(i, reason));
                continue;
            }
            int n = jdbc.update("insert into device_positions (farm_id, device_id, ts, lat, lon, accuracy_m, source)"
                            + " values (?, ?, ?, ?, ?, ?, ?) on conflict (device_id, ts) do nothing",
                    d.getFarmId(), d.getId(), f.ts(), f.lat(), f.lon(), f.accuracyM(), source);
            if (n == 1) accepted++;
            else duplicates++;
        }
        return new IngestResult(accepted, duplicates, rejected);
    }

    private static String reason(Device d, boolean tracker, PositionFix f, Instant latestAllowed) {
        if (f == null || !d.getSerial().equals(f.deviceSerial())) return "device_mismatch";
        if (!tracker) return "not_a_tracker";
        if (f.ts() == null) return "missing_timestamp";
        if (f.lat() == null || f.lon() == null) return "missing_position";
        if (!(Math.abs(f.lat()) <= 90 && Math.abs(f.lon()) <= 180)) return "out_of_range";
        if (f.accuracyM() != null && !(f.accuracyM() >= 0)) return "out_of_range";
        if (f.ts().toInstant().isAfter(latestAllowed)) return "future_timestamp";
        return null;
    }
}
