package com.bumi.agropastura.iot;

import com.bumi.agropastura.entity.Device;
import com.bumi.agropastura.mapper.DeviceMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The timeline starts at the real now: resolved_at and created_at come from the database clock.
 * The paddock is about 220 m square around (106.800, -6.200).
 */
class PaddockAlarmTest extends GpsTestBase {

    static final double IN = -6.200, OUT = -6.205, LON = 106.800;

    @Autowired PaddockAlarmService alarm;
    @Autowired DeviceMapper deviceMapper;

    Instant t;
    int minute;
    UUID group, cow, collar, block;

    @BeforeEach
    void paddock() {
        t = Instant.now();
        group = group(farm);
        cow = animal(farm, group, "COW-1");
        collar = device(farm, "ANIMAL_COLLAR");
        attach(collar, cow, t.minus(Duration.ofDays(30)));
        block = block("North");
        graze(block, t.minus(Duration.ofHours(1)));
    }

    private void attach(UUID device, UUID animal, Instant from) {
        jdbc.update("insert into device_attachments(farm_id, device_id, target_type, target_id, valid_during) "
                + "values (?, ?, 'animal', ?, tstzrange(?::timestamptz, null))", farm.getId(), device, animal, from.toString());
    }

    private UUID block(String name) {
        UUID id = jdbc.queryForObject("insert into blocks(farm_id, code, name, area_m2) values (?, ?, ?, 48000) returning id",
                UUID.class, farm.getId(), code(), name);
        jdbc.update("""
                insert into spatial_feature_versions (farm_id, subject_type, subject_id, version, is_current, valid_during,
                    geom, geom_type, source_srid, calc_srid, source_type, created_by)
                values (?, 'block', ?, 1, true, tstzrange(now() - interval '1 day', null),
                    ST_MakeEnvelope(106.799, -6.201, 106.801, -6.199, 4326), 'Polygon', 32748, 32748, 'manual_draw', ?)""",
                farm.getId(), id, operator);
        return id;
    }

    private void graze(UUID onBlock, Instant recorded) {
        jdbc.update("insert into lvs_grazing(farm_id, group_id, block_id, entered_on, recorded_by, created_at) "
                        + "values (?, ?, ?, current_date, ?, ?::timestamptz)",
                farm.getId(), group, onBlock, operator, recorded.toString());
    }

    /** Stores one fix a minute after the previous one and runs the alarm, as ingest does. */
    private void step(double lat, Double accuracy) {
        Instant ts = t.plusSeconds(60L * ++minute);
        jdbc.update("insert into device_positions(farm_id, device_id, ts, lat, lon, accuracy_m, source) "
                + "values (?, ?, ?::timestamptz, ?, ?, ?, 'simulated')", farm.getId(), collar, ts.toString(), lat, LON, accuracy);
        alarm.evaluate(deviceMapper.selectById(collar), ts);
    }

    /** A fix that arrives without the alarm looking, as in the middle of a late upload. */
    private void store(double lat) {
        Instant ts = t.plusSeconds(60L * ++minute);
        jdbc.update("insert into device_positions(farm_id, device_id, ts, lat, lon, accuracy_m, source) "
                + "values (?, ?, ?::timestamptz, ?, ?, 4, 'simulated')", farm.getId(), collar, ts.toString(), lat, LON);
    }

    @Test
    void oldOutsideFixesDoNotHelpAFreshOne() {
        walk(IN, IN, IN);
        store(OUT);
        store(OUT);
        minute += 300;
        walk(OUT);
        assertEquals(List.of(), alerts());
    }

    @Test
    void aVeryLongLateUploadStillShowsTheEscape() {
        walk(IN, IN, IN);
        for (int i = 0; i < 250; i++) store(OUT);
        walk(OUT);
        assertEquals(List.of("OPEN"), alerts());
    }

    private void walk(double... lats) {
        for (double lat : lats) step(lat, 4.0);
    }

    private List<String> alerts() {
        return jdbc.queryForList("select status from anomaly_alerts where farm_id = ? and code = 'PADDOCK_EXIT' "
                + "order by created_at, status", String.class, farm.getId());
    }

    private void open() {
        walk(IN, IN, IN, OUT, OUT, OUT);
        assertEquals(List.of("OPEN"), alerts());
    }

    @Test
    void opensOnTheThirdOutsideFixAndOnlyOnce() {
        walk(IN, IN, IN, OUT, OUT);
        assertEquals(List.of(), alerts());
        walk(OUT);
        assertEquals(List.of("OPEN"), alerts());
        walk(OUT, OUT, OUT);
        assertEquals(List.of("OPEN"), alerts());
        var row = jdbc.queryForMap("select zone_id, severity, message, occurrence_count, details->>'animalTag' as tag, "
                + "details->>'paddockName' as paddock from anomaly_alerts where farm_id = ?", farm.getId());
        assertEquals(null, row.get("zone_id"));
        assertEquals("WARNING", row.get("severity"));
        assertEquals("Animal COW-1 has left paddock North", row.get("message"));
        assertEquals("COW-1", row.get("tag"));
        assertEquals("North", row.get("paddock"));
        assertEquals(1, row.get("occurrence_count"));
    }

    @Test
    void wobbleIsNotAnExit() {
        walk(IN, IN, IN, OUT, OUT, IN, OUT, OUT);
        assertEquals(List.of(), alerts());
    }

    @Test
    void justOverTheEdgeWithinFiveMetresIsInside() {
        double edge = -6.201 - 0.000036;   // about 4 m south of the fence
        walk(IN, IN, IN);
        for (int i = 0; i < 4; i++) step(edge, 3.0);
        assertEquals(List.of(), alerts());
    }

    @Test
    void badAccuracyIsIgnoredAndMissingAccuracyCountsAsZero() {
        walk(IN, IN, IN);
        for (int i = 0; i < 4; i++) step(OUT, 500.0);
        assertEquals(List.of(), alerts());
        for (int i = 0; i < 3; i++) step(OUT, null);
        assertEquals(List.of("OPEN"), alerts());
    }

    @Test
    void neverArrivedRaisesNothing() {
        walk(OUT, OUT, OUT, OUT, OUT);
        assertEquals(List.of(), alerts());
    }

    @Test
    void comingBackResolves() {
        open();
        walk(IN, IN);
        assertEquals(List.of("OPEN"), alerts());
        walk(IN);
        assertEquals(List.of("RESOLVED"), alerts());
    }

    @Test
    void resolvedByAPersonStaysQuietUntilTheCowHasBeenBack() {
        open();
        // the person resolves at the moment of the last fix (now() is frozen inside this test's transaction)
        jdbc.update("update anomaly_alerts set status = 'RESOLVED', resolved_at = ?::timestamptz where farm_id = ?",
                t.plusSeconds(60L * minute).toString(), farm.getId());
        walk(OUT, OUT, OUT, OUT);
        assertEquals(List.of("RESOLVED"), alerts());
        walk(IN, IN, IN, OUT, OUT, OUT);
        assertEquals(List.of("OPEN", "RESOLVED"), alerts().stream().sorted().toList());
    }

    @Test
    void oldDataRaisesNothing() {
        walk(IN, IN, IN);
        for (int i = 0; i < 3; i++) {
            Instant ts = t.plusSeconds(60L * ++minute);
            jdbc.update("insert into device_positions(farm_id, device_id, ts, lat, lon, accuracy_m, source) "
                    + "values (?, ?, ?::timestamptz, ?, ?, 4, 'simulated')", farm.getId(), collar, ts.toString(), OUT, LON);
        }
        alarm.evaluate(deviceMapper.selectById(collar), t.plus(Duration.ofHours(2)));
        assertEquals(List.of(), alerts());
    }

    @Test
    void aMovedCollarDoesNotCarryTheOldCowsFixes() {
        walk(IN, IN, IN);
        UUID other = animal(farm, group, "COW-2");
        Instant moved = t.plusSeconds(60L * minute + 30);
        jdbc.update("update device_attachments set valid_during = tstzrange(lower(valid_during), ?::timestamptz) "
                + "where device_id = ?", moved.toString(), collar);
        attach(collar, other, moved);
        walk(OUT, OUT, OUT);
        assertEquals(List.of(), alerts());
    }

    @Test
    void noPaddockRaisesNothing() {
        jdbc.update("update lvs_grazing set exited_on = current_date where group_id = ?", group);
        walk(IN, IN, IN, OUT, OUT, OUT);
        assertEquals(List.of(), alerts());
    }

    private void sweepResolves(Runnable change) {
        open();
        alarm.sweep();
        assertEquals(List.of("OPEN"), alerts(), "a silent collar stays open");
        change.run();
        alarm.sweep();
        assertEquals(List.of("RESOLVED"), alerts());
    }

    @Test
    void sweepResolvesWhenTheHerdLeaves() {
        sweepResolves(() -> jdbc.update("update lvs_grazing set exited_on = current_date where group_id = ?", group));
    }

    @Test
    void sweepResolvesWhenTheHerdMovesElsewhere() {
        sweepResolves(() -> {
            jdbc.update("update lvs_grazing set exited_on = current_date where group_id = ?", group);
            graze(block("South"), t);
        });
    }

    @Test
    void sweepResolvesWhenTheAnimalIsGone() {
        sweepResolves(() -> jdbc.update("update lvs_animals set status = 'sold' where id = ?", cow));
    }

    @Test
    void sweepResolvesWhenTheAnimalChangesGroup() {
        sweepResolves(() -> jdbc.update("update lvs_animals set group_id = ? where id = ?", group(farm), cow));
    }

    @Test
    void sweepResolvesWhenTheCollarIsTakenOff() {
        sweepResolves(() -> jdbc.update("update device_attachments set valid_during = 'empty' where device_id = ?", collar));
    }

    @Test
    void sweepResolvesWhenTheShapeIsGone() {
        sweepResolves(() -> jdbc.update("update spatial_feature_versions set is_current = false where subject_id = ?", block));
    }
}
