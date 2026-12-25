package com.bumi.agropastura.service;

import com.bumi.agropastura.dto.CoreOpsDtos.GroupRequest;
import com.bumi.agropastura.dto.CoreOpsDtos.LivestockEventRequest;
import com.bumi.agropastura.dto.CoreOpsDtos.PenAnalyticsDto;
import com.bumi.agropastura.dto.CoreOpsDtos.PenRequest;
import com.bumi.agropastura.engine.modules.fauna.FaunaStockingModule.Group;
import com.bumi.agropastura.events.OutboxDispatcher;
import com.bumi.agropastura.platform.jobs.FaunaScheduler;
import com.bumi.agropastura.platform.jobs.JobQueue;
import com.bumi.agropastura.platform.jobs.JobRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * fauna.thi@1 and fauna.stocking@1 through the database. "Today" is 3 June 2026: livestock events are checked
 * against the real clock, so these days must lie in the past.
 */
class FaunaAnalyticsServiceTest extends FieldModulesTestBase {

    static final UUID SUPERVISOR = UUID.fromString("b0000000-0000-0000-0000-000000000003");
    static final LocalDate TODAY = LocalDate.of(2026, 6, 3), YESTERDAY = TODAY.minusDays(1);
    static final String THI = "fauna.thi", STOCKING = "fauna.stocking";

    @Autowired HerdEventService herds;
    @Autowired FaunaOccupancy occupancy;
    @Autowired FaunaAnalyticsService fauna;
    @Autowired FaunaScheduler faunaScheduler;
    @Autowired OutboxDispatcher dispatcher;
    @Autowired JobQueue queue;
    @Autowired AlertService alertService;

    @BeforeEach
    void faunaClock() {
        clock.now = local(TODAY, "12:00");
        jdbc.update("update farms set timezone = 'Asia/Jakarta' where id = ?", FARM);
        dispatcher.dispatchOnce(1000); // whatever the seed or an earlier test left in the outbox
        jdbc.update("update calc_jobs set status = 'done' where status in ('pending', 'running')");
    }

    // ------------------------------------------------------------ fixtures

    UUID pen(String area) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into livestock_pens (id, farm_id, code, name, area_m2) values (?,?,?,?,?)",
                id, FARM, "T-" + id.toString().substring(0, 8), "Test pen", bd(area));
        return id;
    }

    UUID group(UUID pen, String species, int head, LocalDate registered) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into animal_groups (id, farm_id, code, name, species, pen_id, initial_head, created_at)"
                        + " values (?,?,?,?,?,?,?,?)", id, FARM, "G-" + id.toString().substring(0, 8), "Test group",
                species, pen, head, Timestamp.from(local(registered, "08:00")));
        return id;
    }

    void ledger(UUID group, String type, LocalDate day, int head, String kg, UUID from, UUID to) {
        jdbc.update("insert into livestock_events (id, farm_id, group_id, event_type, head, quantity, uom, from_pen_id,"
                        + " to_pen_id, observed_at, recorded_by) values (gen_random_uuid(),?,?,?,?,?,?,?,?,?,?)",
                FARM, group, type, head, bd(kg), kg == null ? null : "kg", from, to,
                Timestamp.from(local(day, "09:00")), SUPERVISOR);
    }

    UUID record(UUID group, String type, LocalDate day, int head, UUID toPen) {
        return herds.record(FARM, group, new LivestockEventRequest(UUID.randomUUID(), type, head, null, null, null,
                null, toPen, null, null, local(day, "09:00").atOffset(ZoneOffset.UTC), null), SUPERVISOR);
    }

    void climateSensor(UUID pen) {
        UUID dev = UUID.randomUUID();
        jdbc.update("""
                insert into devices (id, farm_id, device_type_version_id, serial, name, is_simulated, key_hash)
                select ?, ?, v.id, ?, 'it', true, 'x' from device_type_versions v join device_types t on t.id = v.device_type_id
                where t.code = 'PEN_CLIMATE' and v.version = 1""", dev, FARM, "IT-" + dev);
        jdbc.update("""
                insert into device_attachments (farm_id, device_id, target_type, target_id, valid_during)
                values (?, ?, 'herd_pen', ?, tstzrange('2026-01-01T00:00:00+07:00', null))""", FARM, dev, pen);
    }

    void climate(UUID pen, LocalDate day, int fromHour, int hours, String temp, String rh) {
        for (int h = fromHour; h < fromHour + hours; h++) {
            Instant start = day.atTime(h, 0).atZone(java.time.ZoneId.of("Asia/Jakarta")).toInstant();
            for (String[] c : new String[][]{{"temp_c", temp}, {"rh_pct", rh}}) {
                jdbc.update("""
                        insert into telemetry_features (farm_id, subject_type, subject_id, channel, period_type,
                            period_start, period_end, mean_value, sample_count, quality)
                        values (?, 'herd_pen', ?, ?, 'hour', ?, ?, ?, 12, 'measured')""",
                        FARM, pen, c[0], Timestamp.from(start), Timestamp.from(start.plus(Duration.ofHours(1))), bd(c[1]));
            }
        }
    }

    void run(String module, UUID pen, LocalDate day) {
        queue.enqueue(new JobRequest(FARM, module, "herd_pen", pen, day, day, "manual"));
        drain();
    }

    int runs(String module, UUID pen) {
        return jdbc.queryForObject("select count(*) from calculation_runs where module = ? and subject_id = ?",
                Integer.class, module, pen);
    }

    List<String> liveCodes(UUID pen) {
        return jdbc.queryForList("select code from anomaly_alerts where farm_id = ? and dedup_key like ?"
                        + " and status <> 'RESOLVED' order by code", String.class, FARM, "herd_pen:" + pen + ":%");
    }

    // ------------------------------------------------------------ THI

    @Test
    void intradayRaisesOnce_andOnlyAWellCoveredClosedDayResolves() {
        UUID pen = pen("60");
        group(pen, "cattle", 10, LocalDate.of(2026, 1, 1));
        climateSensor(pen);
        climate(pen, YESTERDAY, 10, 2, "34", "75");
        clock.now = local(YESTERDAY, "12:30");

        run(THI, pen, YESTERDAY);
        assertEquals(List.of("FAUNA_HEAT_CRITICAL", "FAUNA_HEAT_MILD"), liveCodes(pen));
        assertNull(jdbc.queryForObject("select zone_id from anomaly_alerts where dedup_key = ?", UUID.class,
                "herd_pen:" + pen + ":FAUNA_HEAT_CRITICAL"));
        queue.enqueue(new JobRequest(FARM, THI, "herd_pen", pen, YESTERDAY, YESTERDAY, "scheduled"));
        drain();
        assertEquals(1, runs(THI, pen), "an unchanged running day is not written again");

        // one cool night hour on the next day proves nothing
        clock.now = local(TODAY.plusDays(1), "02:00");
        climate(pen, TODAY, 2, 1, "22", "60");
        run(THI, pen, TODAY);
        assertEquals(List.of("FAUNA_HEAT_CRITICAL", "FAUNA_HEAT_MILD"), liveCodes(pen));

        climate(pen, TODAY, 3, 12, "22", "60");
        run(THI, pen, TODAY);
        assertEquals(List.of(), liveCodes(pen));
    }

    // ------------------------------------------------------------ occupancy

    @Test
    void occupancyFollowsThePenOfTheDay() {
        UUID a = pen("60"), b = pen("60");
        UUID moved = group(b, "cattle", 10, LocalDate.of(2026, 1, 1)); // sits in B today
        ledger(moved, "movement", TODAY, 1, null, a, b);
        ledger(moved, "mortality", TODAY, 4, null, null, null);
        group(a, "cattle", 5, TODAY); // registered later, no earlier events
        ledger(moved, "weighing", LocalDate.of(2026, 5, 1), 10, "300", null, null);
        jdbc.update("insert into lvs_animals (id, organization_id, farm_id, group_id, tag, sex, created_by)"
                + " select '11111111-0000-0000-0000-000000000001', f.organization_id, f.id, ?, 'IT-TAG', 'female', ?"
                + " from farms f where f.id = ?", moved, SUPERVISOR, FARM);
        jdbc.update("insert into livestock_events (id, farm_id, group_id, event_type, head, quantity, uom, animal_id,"
                        + " observed_at, recorded_by) values (gen_random_uuid(),?,?,'weighing',1,900,'kg',"
                        + " '11111111-0000-0000-0000-000000000001',?,?)",
                FARM, moved, Timestamp.from(local(YESTERDAY, "09:00")), SUPERVISOR);

        List<Group> before = occupancy.occupants(FARM, a, YESTERDAY);
        assertEquals(1, before.size());
        assertEquals(10, before.get(0).headCount(), "later deaths do not count yet");
        assertEquals(300.0, before.get(0).avgWeightKg(), 0.001, "a single animal's weight is not the group's");
        assertTrue(occupancy.occupants(FARM, b, YESTERDAY).isEmpty());
        assertEquals(6, occupancy.occupants(FARM, b, TODAY).get(0).headCount());
    }

    // ------------------------------------------------------------ stocking

    @Test
    void stockingRaises_andAnEmptiedPenResolves() {
        UUID a = pen("20"), b = pen("200");
        UUID g = group(a, "cattle", 10, LocalDate.of(2026, 1, 1)); // 10 of 5 allowed
        run(STOCKING, a, YESTERDAY);
        assertEquals(List.of("BATCH_SPLIT_DUE", "OVERCROWDING_WARN"), liveCodes(a));

        ledger(g, "movement", TODAY, 1, null, a, b);
        jdbc.update("update animal_groups set pen_id = ? where id = ?", b, g);
        run(STOCKING, a, TODAY);
        assertEquals(List.of(), liveCodes(a));
    }

    @Test
    void faunaRunsLeaveOtherAlertsAlone() {
        UUID a = pen("200");
        group(a, "cattle", 2, LocalDate.of(2026, 1, 1));
        UUID other = alertService.raiseSystemAlert(FARM, null, "zone:x:PHI_CONFLICT_ON_HARVEST:y",
                "PHI_CONFLICT_ON_HARVEST", "CRITICAL", "m", java.util.Map.of(), YESTERDAY);
        run(STOCKING, a, YESTERDAY);
        run(THI, a, YESTERDAY);
        assertEquals("OPEN", jdbc.queryForObject("select status from anomaly_alerts where id = ?", String.class, other));
    }

    // ------------------------------------------------------------ triggers

    @Test
    void backdatedEventRecalculatesEveryDayOfBothPens() {
        UUID a = pen("60"), b = pen("60");
        UUID g = group(a, "cattle", 10, LocalDate.of(2026, 1, 1));
        record(g, "movement", TODAY.minusDays(3), 1, b);
        dispatcher.dispatchOnce(1000);
        List<LocalDate> three = List.of(TODAY.minusDays(3), TODAY.minusDays(2), YESTERDAY);
        assertEquals(three, pending(STOCKING, a));
        assertEquals(three, pending(STOCKING, b));
        drain();

        record(g, "mortality", TODAY.minusDays(2), 1, null);
        dispatcher.dispatchOnce(1000);
        assertEquals(List.of(TODAY.minusDays(2), YESTERDAY), pending(STOCKING, b));
        assertEquals(List.of(), pending(STOCKING, a), "the group had already left that pen");
    }

    @Test
    void newGroupsAndAreaChangesAreRecalculatedAtOnce() {
        UUID created = herds.createPen(FARM, new PenRequest("IT-NEW", "New", false, null, new BigDecimal("30")));
        assertEquals(List.of(YESTERDAY, TODAY), pending(STOCKING, created));
        drain();
        herds.createGroup(FARM, new GroupRequest("IT-G", "g", "cattle", created, 3));
        assertEquals(List.of(TODAY), pending(STOCKING, created));
        drain();
        herds.setPenArea(FARM, created, new BigDecimal("8"));
        assertEquals(List.of(YESTERDAY, TODAY), pending(STOCKING, created));
        drain();
        assertEquals(List.of("BATCH_SPLIT_DUE", "OVERCROWDING_WARN"), liveCodes(created));
    }

    @Test
    void schedulerAndReadApi() {
        UUID a = pen("60"), b = pen(null);
        group(a, "cattle", 3, LocalDate.of(2026, 1, 1));
        climateSensor(a);
        climate(a, TODAY, 8, 2, "24", "60");

        faunaScheduler.tick();
        assertEquals(List.of(YESTERDAY, TODAY), pending(THI, a));
        assertEquals(List.of(YESTERDAY), pending(STOCKING, a));
        assertEquals(List.of(YESTERDAY), pending(STOCKING, b));
        assertEquals(List.of(), pending(THI, b));
        drain();
        faunaScheduler.tick();
        assertEquals(List.of(), pending(STOCKING, a), "a closed day is scheduled once");

        PenAnalyticsDto dto = fauna.analytics(FARM).stream().filter(p -> p.penId().equals(a)).findFirst().orElseThrow();
        assertEquals(TODAY, dto.thi().date());
        assertNotNull(dto.thi().runId());
        assertEquals(0.2, dto.stocking().utilizationRatio(), 0.001);
        PenAnalyticsDto unmeasured = fauna.analytics(FARM).stream().filter(p -> p.penId().equals(b)).findFirst().orElseThrow();
        assertEquals("incomplete", unmeasured.stocking().status());
        assertNull(unmeasured.stocking().utilizationRatio());
        assertNull(unmeasured.thi());
    }
}
