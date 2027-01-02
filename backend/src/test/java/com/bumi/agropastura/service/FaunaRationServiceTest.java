package com.bumi.agropastura.service;

import com.bumi.agropastura.events.OutboxDispatcher;
import com.bumi.agropastura.livestock.LivestockDtos.FeedingRequest;
import com.bumi.agropastura.livestock.LivestockDtos.RationRequest;
import com.bumi.agropastura.livestock.LivestockService;
import com.bumi.agropastura.platform.jobs.FaunaScheduler;
import com.bumi.agropastura.platform.jobs.JobQueue;
import com.bumi.agropastura.platform.jobs.JobRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** fauna.ration@1 through the database. "Today" is 3 June 2026: events are checked against the real clock. */
class FaunaRationServiceTest extends FieldModulesTestBase {

    static final UUID SUPERVISOR = UUID.fromString("b0000000-0000-0000-0000-000000000003");
    static final LocalDate TODAY = LocalDate.of(2026, 6, 3), YESTERDAY = TODAY.minusDays(1);
    static final String RATION = "fauna.ration", APPETITE = "APPETITE_DROP_ALERT", STOCK = "FEED_INVENTORY_LOW";

    @Autowired LivestockService livestock;
    @Autowired FaunaRationService rations;
    @Autowired FaunaScheduler faunaScheduler;
    @Autowired OutboxDispatcher dispatcher;
    @Autowired JobQueue queue;

    UUID org, item, lot, bin;

    @BeforeEach
    void setUp() {
        clock.now = local(TODAY, "12:00");
        jdbc.update("update farms set timezone = 'Asia/Jakarta' where id = ?", FARM);
        dispatcher.dispatchOnce(1000);
        jdbc.update("update calc_jobs set status = 'done' where status in ('pending', 'running')");
        org = jdbc.queryForObject("select organization_id from farms where id = ?", UUID.class, FARM);
        item = UUID.randomUUID();
        lot = UUID.randomUUID();
        bin = UUID.randomUUID();
        UUID warehouse = UUID.randomUUID();
        String code = item.toString().substring(0, 8);
        jdbc.update("insert into inv_items (id, organization_id, code, name, category, uom_code, created_by)"
                + " values (?,?,?,?,'feed','kg',?)", item, org, "F-" + code, "Test feed", SUPERVISOR);
        jdbc.update("insert into inv_warehouses (id, organization_id, farm_id, code, name, created_by)"
                + " values (?,?,?,?,?,?)", warehouse, org, FARM, "W-" + code, "Test store", SUPERVISOR);
        jdbc.update("insert into inv_bins (id, warehouse_id, farm_id, code, created_by) values (?,?,?,'B1',?)",
                bin, warehouse, FARM, SUPERVISOR);
        jdbc.update("insert into inv_lots (id, organization_id, farm_id, item_id, lot_code, created_by)"
                + " values (?,?,?,?,'L1',?)", lot, org, FARM, item, SUPERVISOR);
    }

    // ------------------------------------------------------------ fixtures

    void receive(int kg) {
        jdbc.update("insert into inv_ledger (farm_id, item_id, lot_id, bin_id, movement_type, quantity, recorded_by)"
                + " values (?,?,?,?,'receipt',?,?)", FARM, item, lot, bin, kg, SUPERVISOR);
    }

    UUID pen() {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into livestock_pens (id, farm_id, code, name, area_m2) values (?,?,?,?,60)",
                id, FARM, "R-" + id.toString().substring(0, 8), "Ration pen");
        return id;
    }

    /** 10 cattle on 2 kg a head: 20 kg expected a day. */
    UUID herd(UUID pen) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into animal_groups (id, farm_id, code, name, species, pen_id, initial_head, created_at)"
                        + " values (?,?,?,?,'cattle',?,10,?)", id, FARM, "H-" + id.toString().substring(0, 8), "Herd",
                pen, Timestamp.from(local(LocalDate.of(2026, 1, 1), "08:00")));
        jdbc.update("insert into lvs_ration_plans (farm_id, group_id, item_id, kg_per_head_day, valid_from, created_by)"
                + " values (?,?,?,2,'2026-01-01',?)", FARM, id, item, SUPERVISOR);
        return id;
    }

    void fed(UUID herd, LocalDate day, int kg) {
        jdbc.update("insert into livestock_events (id, farm_id, group_id, event_type, head, quantity, uom, item_id,"
                        + " observed_at, recorded_by) values (gen_random_uuid(),?,?,'feeding',10,?,'kg',?,?,?)",
                FARM, herd, kg, item, Timestamp.from(local(day, "07:00")), SUPERVISOR);
    }

    void run(UUID herd, LocalDate day) {
        queue.enqueue(new JobRequest(FARM, RATION, "herd", herd, day, day, "manual"));
        drain();
    }

    List<String> live(UUID herd) {
        return jdbc.queryForList("select code from anomaly_alerts where farm_id = ? and dedup_key like ?"
                + " and status <> 'RESOLVED' order by code", String.class, FARM, "herd:" + herd + ":%");
    }

    String latest(UUID herd, LocalDate day, String jsonPath) {
        return jdbc.queryForObject("select r." + jsonPath + " from calculation_results r join calculation_runs c"
                + " on c.id = r.run_id where c.module = ? and c.subject_id = ? and c.calc_date = ?"
                + " order by r.created_at desc limit 1", String.class, RATION, herd, java.sql.Date.valueOf(day));
    }

    // ------------------------------------------------------------ tests

    @Test
    void aLoggedFeedingRunsTheModuleThroughTheOutbox() {
        receive(1000);
        UUID herd = herd(pen());
        livestock.feed(FARM, org, SUPERVISOR, new FeedingRequest(herd, item, bd("19"), TODAY), "feed-" + herd);
        dispatcher.dispatchOnce(1000);
        drain();

        assertEquals("19.0", latest(herd, TODAY, "outputs->>'actualFeedKg'"));
        assertEquals("20.0", latest(herd, TODAY, "outputs->>'expectedFeedKg'"));
        assertEquals(List.of(), live(herd));
    }

    @Test
    void savingARationPlanRunsYesterdayAndToday() {
        receive(1000);
        UUID herd = herd(pen());
        livestock.planRation(FARM, org, SUPERVISOR, new RationRequest(herd, item, bd("3"), TODAY));
        drain();

        assertEquals("20.0", latest(herd, YESTERDAY, "outputs->>'expectedFeedKg'"));
        assertEquals("30.0", latest(herd, TODAY, "outputs->>'expectedFeedKg'"));
    }

    @Test
    void threeLowDaysRaiseAndAGapNeverClosesTheAlert() {
        receive(1000);
        UUID herd = herd(pen());
        for (int i = 3; i >= 1; i--) fed(herd, TODAY.minusDays(i), 10);
        run(herd, YESTERDAY);
        assertEquals(List.of(APPETITE), live(herd));

        clock.now = local(TODAY.plusDays(1), "02:00");
        run(herd, TODAY); // nothing logged today
        assertEquals(List.of(APPETITE), live(herd));

        fed(herd, TODAY, 20);
        run(herd, TODAY);
        assertEquals(List.of(), live(herd));
    }

    @Test
    void aBackdatedRunSkipsTheStockCheckWithoutClosingIt() {
        receive(100); // 5 days of 20 kg
        UUID herd = herd(pen());
        run(herd, TODAY);
        assertEquals(List.of(STOCK), live(herd));

        fed(herd, TODAY.minusDays(3), 20);
        receive(10_000);
        run(herd, TODAY.minusDays(3));

        assertEquals(List.of(STOCK), live(herd));
        assertFalse(latest(herd, TODAY.minusDays(3), "flags->>'evaluatedCodes'").contains(STOCK));
        run(herd, TODAY);
        assertEquals(List.of(), live(herd));
    }

    @Test
    void reservedAndExpiredStockDoNotCount() {
        receive(1000);
        jdbc.update("insert into inv_reservations (farm_id, item_id, quantity, reference_type, reference_id, created_by)"
                + " values (?,?,960,'work_order',?,?)", FARM, item, UUID.randomUUID(), SUPERVISOR);
        UUID herd = herd(pen());
        run(herd, TODAY);

        assertEquals("2.0", latest(herd, TODAY, "outputs->>'runwayDays'"));
        assertEquals("CRITICAL", jdbc.queryForObject("select severity from anomaly_alerts where dedup_key = ?",
                String.class, "herd:" + herd + ":" + STOCK));
    }

    @Test
    void theHeatDayOfThePenLowersExpectedFeedAndIsRecordedAsAnInput() {
        receive(1000);
        UUID pen = pen();
        UUID herd = herd(pen);
        UUID dev = UUID.randomUUID();
        jdbc.update("""
                insert into devices (id, farm_id, device_type_version_id, serial, name, is_simulated, key_hash)
                select ?, ?, v.id, ?, 'it', true, 'x' from device_type_versions v join device_types t
                  on t.id = v.device_type_id where t.code = 'PEN_CLIMATE' and v.version = 1""", dev, FARM, "IT-" + dev);
        jdbc.update("""
                insert into device_attachments (farm_id, device_id, target_type, target_id, valid_during)
                values (?, ?, 'herd_pen', ?, tstzrange(?, null))""", FARM, dev, pen,
                Timestamp.from(YESTERDAY.minusDays(1).atStartOfDay(java.time.ZoneId.of("Asia/Jakarta")).toInstant()));
        for (int h = 0; h < 24; h++) {
            Instant start = YESTERDAY.atTime(h, 0).atZone(java.time.ZoneId.of("Asia/Jakarta")).toInstant();
            for (String[] c : new String[][]{{"temp_c", "34"}, {"rh_pct", "75"}}) {
                jdbc.update("""
                        insert into telemetry_features (farm_id, subject_type, subject_id, channel, period_type,
                            period_start, period_end, mean_value, sample_count, quality)
                        values (?, 'herd_pen', ?, ?, 'hour', ?, ?, ?, 12, 'measured')""",
                        FARM, pen, c[0], Timestamp.from(start), Timestamp.from(start.plus(Duration.ofHours(1))), bd(c[1]));
            }
        }
        queue.enqueue(new JobRequest(FARM, "fauna.thi", "herd_pen", pen, YESTERDAY, YESTERDAY, "manual"));
        drain(); // the THI run queues the herd
        drain();

        assertEquals("0.75", latest(herd, YESTERDAY, "outputs->>'heatFactor'"));
        assertEquals("15.0", latest(herd, YESTERDAY, "outputs->>'expectedFeedKg'"));
        assertEquals(1, jdbc.queryForObject("select count(*) from run_input_refs i join calculation_runs c"
                + " on c.id = i.run_id where c.module = ? and c.subject_id = ? and c.calc_date = ?"
                + " and i.ref_type = 'prior_result'", Integer.class, RATION, herd, java.sql.Date.valueOf(YESTERDAY)));
        assertEquals(2, jdbc.queryForObject("select count(*) from anomaly_alerts where dedup_key like ?"
                        + " and status <> 'RESOLVED'", Integer.class, "herd_pen:" + pen + ":%"),
                "a ration run leaves the pen's heat alerts alone");
    }

    @Test
    void nightlyStillRunsAnEmptiedHerdSoItsAlertsClose() {
        receive(100);
        UUID herd = herd(pen());
        run(herd, TODAY);
        assertEquals(List.of(STOCK), live(herd));

        jdbc.update("insert into livestock_events (id, farm_id, group_id, event_type, head, observed_at, recorded_by)"
                        + " values (gen_random_uuid(),?,?,'sale',10,?,?)", FARM, herd,
                Timestamp.from(local(TODAY, "13:00")), SUPERVISOR);
        clock.now = local(TODAY.plusDays(1), "02:00");
        faunaScheduler.tick();
        drain();

        assertEquals(List.of(), live(herd));
        var row = rations.analytics(FARM).stream().filter(a -> a.groupId().equals(herd)).findFirst().orElseThrow();
        assertEquals(0.0, row.expectedFeedKg());
        assertEquals(List.of(), row.activeCodes());
    }
}
