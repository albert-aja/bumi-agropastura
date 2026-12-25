package com.bumi.agropastura.iot.ingest;

import com.bumi.agropastura.entity.CalcConfigVersion;
import com.bumi.agropastura.entity.Device;
import com.bumi.agropastura.entity.DeviceTypeVersion;
import com.bumi.agropastura.entity.TelemetryReading;
import com.bumi.agropastura.mapper.DeviceTypeVersionMapper;
import com.bumi.agropastura.mapper.TelemetryReadingMapper;
import com.bumi.agropastura.platform.ConfigResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** How a batch is split into insert statements. The stored rows and counts are covered by IngestTest. */
class IngestBatchTest {

    static final Instant NOW = Instant.parse("2026-03-02T00:00:00Z");

    final TelemetryReadingMapper readings = mock(TelemetryReadingMapper.class);
    final DeviceTypeVersionMapper types = mock(DeviceTypeVersionMapper.class);
    final ConfigResolver configs = mock(ConfigResolver.class);
    final IngestService service = new IngestService(readings, types, configs);
    final Device device = new Device();
    final List<Integer> statements = new ArrayList<>();

    @BeforeEach
    void setUp() {
        device.setId(UUID.randomUUID()); device.setFarmId(UUID.randomUUID()); device.setSerial("S");
        device.setDeviceTypeVersionId(UUID.randomUUID());
        DeviceTypeVersion v = new DeviceTypeVersion();
        v.setChannels(List.of(Map.of("channel", "temp_c", "unit", "C")));
        when(types.selectById(device.getDeviceTypeVersionId())).thenReturn(v);
        CalcConfigVersion cfg = new CalcConfigVersion();
        cfg.setConfig(Map.of("max_batch", 5000, "future_skew_min", 5));
        when(configs.resolveForFarm(eq("telemetry_aggregation"), any(), any())).thenReturn(cfg);
        when(readings.insertIgnoringDuplicates(anyList())).thenAnswer(i -> {
            List<TelemetryReading> rows = i.getArgument(0);
            statements.add(rows.size());
            return rows.size() - 1;   // one row of every statement already existed
        });
    }

    private IngestReading reading(String serial, int i) {
        return new IngestReading(serial, "temp_c", NOW.minusSeconds(i).atOffset(ZoneOffset.UTC), BigDecimal.ONE, "C", 0);
    }

    @Test
    void oneStatementPerChunk_countsAddUp() {
        List<IngestReading> batch = new ArrayList<>();
        for (int i = 0; i < IngestService.INSERT_CHUNK * 2 + 1; i++) batch.add(reading("S", i));

        IngestResult r = service.ingest(device, batch, NOW);

        assertEquals(List.of(IngestService.INSERT_CHUNK, IngestService.INSERT_CHUNK, 1), statements);
        assertEquals(batch.size() - 3, r.accepted());
        assertEquals(3, r.duplicates());
        assertEquals(List.of(), r.rejected());
    }

    @Test
    void nothingToStore_runsNoStatement() {
        IngestResult r = service.ingest(device, List.of(reading("OTHER", 0)), NOW);
        assertEquals(List.of(), statements);
        assertEquals(0, r.accepted());
        assertEquals(0, r.duplicates());
        assertEquals(1, r.rejected().size());
    }
}
