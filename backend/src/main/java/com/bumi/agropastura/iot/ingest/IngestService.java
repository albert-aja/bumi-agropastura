package com.bumi.agropastura.iot.ingest;

import com.bumi.agropastura.entity.Device;
import com.bumi.agropastura.entity.DeviceTypeVersion;
import com.bumi.agropastura.entity.TelemetryReading;
import com.bumi.agropastura.mapper.DeviceTypeVersionMapper;
import com.bumi.agropastura.mapper.TelemetryReadingMapper;
import com.bumi.agropastura.platform.ConfigResolver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.*;

/**
 * Validates and stores raw readings. Per reading, in order: device mismatch and unknown channel are rejected and not
 * stored; null value, unit mismatch, out of range and future timestamp are stored as quality missing (value null,
 * raw_value kept, reject_reason set); everything else is measured. Rows go in with multi-row inserts, idempotent on
 * (device, channel, ts, seq): of two readings with the same key the first in the batch is stored.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class IngestService {

    /** Rows per insert statement: 500 x 11 parameters stays far below Postgres' 65535. */
    static final int INSERT_CHUNK = 500;

    private final TelemetryReadingMapper readings;
    private final DeviceTypeVersionMapper typeVersions;
    private final ConfigResolver configs;

    @Transactional(timeout = 30)   // bounds how far received_at (= tx start) can lag commit; see AggregationService.OVERLAP
    public IngestResult ingest(Device d, List<IngestReading> rs, Instant now) {
        String source = Boolean.TRUE.equals(d.getIsSimulated()) ? "simulated" : "iot_sensor";
        return ingestWithSource(d, rs, now, source);
    }

    @Transactional(timeout = 30)
    public IngestResult ingestWithSource(Device d, List<IngestReading> rs, Instant now, String source) {
        if (!"simulated".equals(source) && !"iot_sensor".equals(source)) {
            throw new IllegalArgumentException("invalid telemetry source: " + source);
        }
        Map<String, Object> cfg = configs.resolveForFarm("telemetry_aggregation", LocalDate.ofInstant(now, ZoneOffset.UTC), d.getFarmId()).getConfig();
        int maxBatch = ((Number) cfg.get("max_batch")).intValue();
        long futureSkewMin = ((Number) cfg.get("future_skew_min")).longValue();
        if (rs == null || rs.isEmpty() || rs.size() > maxBatch) {
            throw new IllegalArgumentException("batch must contain 1.." + maxBatch + " readings");
        }
        Map<String, Map<String, Object>> channels = channels(d);
        Instant latestAllowed = now.plusSeconds(futureSkewMin * 60);

        List<TelemetryReading> rows = new ArrayList<>(rs.size());
        List<IngestResult.Rejection> rejected = new ArrayList<>();
        for (int i = 0; i < rs.size(); i++) {
            IngestReading r = rs.get(i);
            if (r == null || !d.getSerial().equals(r.deviceSerial())) {
                rejected.add(new IngestResult.Rejection(i, "device_mismatch"));
                continue;
            }
            Map<String, Object> ch = r.channel() == null ? null : channels.get(r.channel());
            if (ch == null) {
                rejected.add(new IngestResult.Rejection(i, "unknown_channel"));
                continue;
            }
            if (r.ts() == null) {   // ts is part of the idempotency key and cannot be stored without one
                rejected.add(new IngestResult.Rejection(i, "missing_timestamp"));
                continue;
            }
            String reason = missingReason(r, ch, latestAllowed);
            String normalizedUnit = UnitNormalizer.normalize(r.unit());
            if ("unit_mismatch".equals(reason) && r.unit() != null && !r.unit().isBlank()
                    && !UnitNormalizer.isKnown(r.unit())) {
                log.warn("device {} channel {} sent unrecognized unit '{}'",
                        d.getSerial(), r.channel(), r.unit().trim());
            }
            TelemetryReading t = new TelemetryReading();
            t.setFarmId(d.getFarmId());
            t.setDeviceId(d.getId());
            t.setChannel(r.channel());
            t.setTs(r.ts());
            t.setSeq(r.seq() == null ? 0 : r.seq());
            t.setValue(reason == null ? r.value() : null);
            t.setRawValue(r.value());
            t.setUnit(normalizedUnit);
            t.setSource(source);
            t.setQuality(reason == null ? "measured" : "missing");
            t.setRejectReason(reason);
            rows.add(t);
            if (reason != null) rejected.add(new IngestResult.Rejection(i, reason));
        }
        int accepted = 0;
        for (int from = 0; from < rows.size(); from += INSERT_CHUNK) {
            accepted += readings.insertIgnoringDuplicates(rows.subList(from, Math.min(from + INSERT_CHUNK, rows.size())));
        }
        return new IngestResult(accepted, rows.size() - accepted, rejected);
    }

    /** Null when the reading is a valid measurement, else the reason it is stored as missing. */
    static String missingReason(IngestReading r, Map<String, Object> ch, Instant latestAllowed) {
        if (r.value() == null) return "null_value";
        if (!Objects.equals(normalizeUnit(ch.get("unit")), normalizeUnit(r.unit()))) return "unit_mismatch";
        if (ch.get("min") instanceof Number min && r.value().compareTo(new BigDecimal(min.toString())) < 0) return "out_of_range";
        if (ch.get("max") instanceof Number max && r.value().compareTo(new BigDecimal(max.toString())) > 0) return "out_of_range";
        if (r.ts().toInstant().isAfter(latestAllowed)) return "future_timestamp";
        return null;
    }

    /** Canonically equivalent spellings (Unicode NFC and unambiguous unit aliases) compare equal. */
    private static Object normalizeUnit(Object unit) {
        return unit instanceof String s ? UnitNormalizer.normalize(s) : unit;
    }

    private Map<String, Map<String, Object>> channels(Device d) {
        DeviceTypeVersion v = typeVersions.selectById(d.getDeviceTypeVersionId());
        Map<String, Map<String, Object>> out = new HashMap<>();
        if (v != null && v.getChannels() != null) {
            for (Map<String, Object> c : v.getChannels()) out.put(String.valueOf(c.get("channel")), c);
        }
        return out;
    }
}
