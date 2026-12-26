package com.bumi.agropastura.service;

import com.bumi.agropastura.dto.CoreOpsDtos.HarvestRequest;
import com.bumi.agropastura.entity.AnomalyAlert;
import com.bumi.agropastura.entity.CalculationResult;
import com.bumi.agropastura.harvest.HarvestDtos.*;
import com.bumi.agropastura.harvest.HarvestJobs;
import com.bumi.agropastura.harvest.HarvestRecordService;
import com.bumi.agropastura.harvest.HarvestSetupService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * harvest.trip@1 and harvest.block@1 through the database. Dates lie in the real past, because the services refuse
 * device times ahead of the real clock.
 */
class HarvestRunTest extends FieldModulesTestBase {

    static final String TRIP = "harvest.trip", BLOCK = "harvest.block";
    static final LocalDate TODAY = LocalDate.of(2026, 6, 10), YESTERDAY = TODAY.minusDays(1),
            START = TODAY.minusDays(9);
    static final UUID CREW = UUID.fromString("b0000000-0000-0000-0000-000000000004");
    static final UUID PICKER = UUID.fromString("b0000000-0000-0000-0000-000000000005");
    static final UUID SUPERVISOR = UUID.fromString("b0000000-0000-0000-0000-000000000003");

    @Autowired HarvestRecordService records;
    @Autowired HarvestSetupService setup;
    @Autowired CropOpsService cropOps;
    @Autowired HarvestJobs harvestJobs;
    @Autowired List<ModuleRunner> runners;

    @BeforeEach
    void june() {
        clock.now = local(TODAY, "12:00");
    }

    // ---------------------------------------------------------------- helpers

    ModuleRunRecorder.Outcome run(String module, UUID farm, UUID subject, LocalDate day, String key, UUID user) {
        return runners.stream().filter(r -> r.subjectType(module) != null).findFirst().orElseThrow()
                .run(module, farm, subject, day, key, user);
    }

    void start(LocalDate day) {
        setup.setStartDate(FARM, new SettingsRequest(day), SUPERVISOR);
    }

    UUID weight(UUID zone, String kg) {
        UUID id = UUID.randomUUID();
        return setup.addBunchWeight(FARM, new BunchWeightRequest(id, zone, bd(kg), 20, START), SUPERVISOR);
    }

    UUID load(LocalDate day, UUID zone, int bunches) {
        return saveLoad(day, zone, bunches, CREW, null, false);
    }

    UUID saveLoad(LocalDate day, UUID zone, int bunches, UUID user, UUID corrects, boolean voided) {
        return records.addLoad(FARM, new TruckLoadRequest(UUID.randomUUID(), "B 1 AB", "Driver",
                List.of(new LoadLine(zone, bunches)), local(day, "10:00").atOffset(ZoneOffset.UTC), corrects, voided),
                user);
    }

    UUID mill() {
        return setup.addMill(FARM, new MillRequest("M-" + UUID.randomUUID()), SUPERVISOR);
    }

    /** Tare 3000 kg, weighed an hour after the load left. */
    UUID ticket(UUID loadId, LocalDate day, String gross) {
        return records.addTicket(FARM, new MillTicketRequest(UUID.randomUUID(), loadId, mill(), "T1", bd(gross),
                bd("3000"), null, local(day, "11:00").atOffset(ZoneOffset.UTC), null, false), CREW);
    }

    UUID harvest(LocalDate day, UUID zone, String quantity, String uom, UUID user, UUID corrects) {
        return cropOps.harvest(FARM, new HarvestRequest(UUID.randomUUID(), zone, bd(quantity), uom, null, null,
                local(day, "08:00").atOffset(ZoneOffset.UTC), corrects, false), user, false);
    }

    List<AnomalyAlert> liveAlerts(String code) {
        return alertsOf(code).stream().filter(a -> !"RESOLVED".equals(a.getStatus())).toList();
    }

    CalculationResult trip(UUID loadRoot, LocalDate day) {
        CalculationResult r = latest(TRIP, loadRoot, day);
        assertNotNull(r, "no trip result");
        return r;
    }

    /** 410 bunches of 15 kg expected 6150 kg; the mill weighed 5720 kg. */
    UUID gapTrip(LocalDate day, UUID zone) {
        weight(zone, "15");
        UUID load = load(day, zone, 410);
        ticket(load, day, "8720");
        return load;
    }

    // ---------------------------------------------------------------- tests

    @Test
    void gapIsStoredAndAlerted() {
        start(START);
        UUID load = gapTrip(YESTERDAY, CORN01);
        drain();

        CalculationResult r = trip(load, YESTERDAY);
        assertEquals(-6.992, num(r.getOutputs(), "gapPct"), 1e-9);
        assertTrue(r.getCalculationTraceJson().size() >= 5, "trace steps: " + r.getCalculationTraceJson());
        List<AnomalyAlert> gap = liveAlerts("HARVEST_WEIGHT_GAP");
        assertEquals(1, gap.size());
        assertNull(gap.get(0).getZoneId());
        assertEquals(load + ":HARVEST_WEIGHT_GAP", gap.get(0).getDedupKey());
        assertEquals(List.of("bunch_weight", "calc_config_version", "mill_ticket", "truck_load"),
                jdbc.queryForList("select ref_type from run_input_refs where run_id = ? order by ref_type",
                        String.class, r.getRunId()));
    }

    @Test
    void weightEnteredLate_comparesByItself() {
        start(START);
        UUID load = load(YESTERDAY, CORN01, 410);
        ticket(load, YESTERDAY, "8720");
        drain();
        assertEquals("no_bunch_weight", trip(load, YESTERDAY).getOutputs().get("comparison"));
        assertFalse(live("HARVEST_WEIGHT_GAP"));

        weight(CORN01, "15");
        drain();
        assertEquals("compared", trip(load, YESTERDAY).getOutputs().get("comparison"));
        assertTrue(live("HARVEST_WEIGHT_GAP"));
    }

    @Test
    void lateHarvestReport_clearsOverload() {
        start(START);
        load(YESTERDAY, CORN01, 10);
        drain();
        List<AnomalyAlert> over = liveAlerts("HARVEST_OVERLOADED");
        assertEquals(1, over.size());
        assertEquals(CORN01, over.get(0).getZoneId());

        harvest(YESTERDAY, CORN01, "10", "bunch", PICKER, null);
        drain();
        assertFalse(live("HARVEST_OVERLOADED"));
    }

    @Test
    void ticketArrives_closesMissingTicket_alsoWithoutBunchWeight() {
        start(START);
        UUID load = load(YESTERDAY, CORN01, 10);
        drain();
        assertTrue(live("HARVEST_TICKET_MISSING"), "26 hours after loading");

        ticket(load, YESTERDAY, "3150");
        drain();
        assertFalse(live("HARVEST_TICKET_MISSING"));
        assertEquals("no_bunch_weight", trip(load, YESTERDAY).getOutputs().get("comparison"));
    }

    @Test
    void voidedLoad_closesItsAlerts() {
        start(START);
        UUID load = gapTrip(YESTERDAY, CORN01);
        drain();
        assertTrue(live("HARVEST_WEIGHT_GAP"));
        assertTrue(live("HARVEST_OVERLOADED"));

        saveLoad(YESTERDAY, CORN01, 410, SUPERVISOR, load, true);
        drain();
        assertFalse(live("HARVEST_WEIGHT_GAP"));
        assertFalse(live("HARVEST_OVERLOADED"));
        assertEquals("voided", trip(load, YESTERDAY).getOutputs().get("comparison"));
    }

    @Test
    void correctedLoadDate_keepsOneAlert() {
        start(START);
        UUID load = gapTrip(YESTERDAY, CORN01);
        drain();
        saveLoad(YESTERDAY.minusDays(1), CORN01, 410, SUPERVISOR, load, false);
        drain();
        assertEquals(1, liveAlerts("HARVEST_WEIGHT_GAP").size());
        assertEquals(1, alertsOf("HARVEST_WEIGHT_GAP").size());
    }

    @Test
    void twoTripsAndBlocks_doNotCloseEachOther() {
        start(START);
        UUID water = waterAlert(CORN01);
        UUID first = gapTrip(YESTERDAY, CORN01);
        gapTrip(YESTERDAY, CORN02);
        drain();
        assertEquals(2, liveAlerts("HARVEST_WEIGHT_GAP").size());
        assertEquals(2, liveAlerts("HARVEST_OVERLOADED").size());

        saveLoad(YESTERDAY, CORN01, 410, SUPERVISOR, first, true);
        drain();
        assertEquals(1, liveAlerts("HARVEST_WEIGHT_GAP").size());
        assertEquals(List.of(CORN02), liveAlerts("HARVEST_OVERLOADED").stream().map(AnomalyAlert::getZoneId).toList());
        assertEquals("OPEN", alerts.selectById(water).getStatus());
    }

    @Test
    void beforeStartDate_isIgnored() {
        UUID load = load(YESTERDAY, CORN01, 10);
        assertEquals("skipped", run(TRIP, FARM, load, YESTERDAY, key(), null).status(), "no start date");
        assertEquals("skipped", run(BLOCK, FARM, CORN01, TODAY, key(), null).status(), "no start date");

        start(TODAY);
        assertEquals("skipped", run(TRIP, FARM, load, YESTERDAY, key(), null).status());
        drain();
        assertFalse(live("HARVEST_TICKET_MISSING"));
        assertFalse(live("HARVEST_OVERLOADED"));
    }

    @Test
    void laterStartDate_resolvesAlertsOfExcludedRecords() {
        start(START);
        gapTrip(YESTERDAY, CORN01);
        load(YESTERDAY, CORN02, 10);
        drain();
        assertTrue(live("HARVEST_WEIGHT_GAP"));
        assertTrue(live("HARVEST_TICKET_MISSING"));
        assertEquals(2, liveAlerts("HARVEST_OVERLOADED").size());

        start(TODAY);
        drain();
        assertFalse(live("HARVEST_WEIGHT_GAP"));
        assertFalse(live("HARVEST_TICKET_MISSING"));
        assertFalse(live("HARVEST_OVERLOADED"));
    }

    @Test
    void independence() {
        start(START);
        harvest(YESTERDAY.minusDays(1), CORN01, "10", "bunch", CREW, null);
        load(YESTERDAY, CORN01, 10);
        harvest(YESTERDAY.minusDays(3), CORN02, "10", "bunch", CREW, null);
        load(YESTERDAY, CORN02, 10);
        harvest(YESTERDAY, NAPIER, "10", "bunch", PICKER, null);
        load(YESTERDAY, NAPIER, 10);
        drain();
        List<AnomalyAlert> found = liveAlerts("HARVEST_NOT_INDEPENDENT");
        assertEquals(1, found.size());
        assertEquals("INFO", found.get(0).getSeverity());
    }

    @Test
    void supervisorCorrections_doNotClearNotIndependent() {
        start(START);
        UUID report = harvest(YESTERDAY, CORN01, "10", "bunch", CREW, null);
        UUID load = load(YESTERDAY, CORN01, 10);
        drain();
        assertTrue(live("HARVEST_NOT_INDEPENDENT"));

        saveLoad(YESTERDAY, CORN01, 11, SUPERVISOR, load, false);
        drain();
        assertTrue(live("HARVEST_NOT_INDEPENDENT"), "load corrected by a supervisor");

        UUID fixed = harvest(YESTERDAY, CORN01, "11", "bunch", SUPERVISOR, report);
        harvest(YESTERDAY, CORN01, "12", "bunch", SUPERVISOR, fixed);
        drain();
        assertTrue(live("HARVEST_NOT_INDEPENDENT"), "report corrected twice by a supervisor");
    }

    @Test
    void ticketWeighedBeforeLoading_isKeptInProvenance() {
        start(START);
        UUID load = load(YESTERDAY, CORN01, 10);
        ticket(load, YESTERDAY.minusDays(1), "3150");
        drain();
        assertEquals(true, ((java.util.Map<?, ?>) trip(load, YESTERDAY).getOutputs().get("provenance"))
                .get("weighedBeforeLoaded"));
    }

    @Test
    void zoneWithOnlyOtherUnits_isRecalculatedFromTheStartDate() {
        harvest(YESTERDAY, CORN01, "3", "crate", PICKER, null);
        jdbc.update("update calc_jobs set status = 'done' where status = 'pending'");
        start(START);
        assertEquals(List.of(TODAY), pending(BLOCK, CORN01));
    }

    @Test
    void scheduler_enqueuesOncePerDay() {
        start(START);
        UUID open = load(YESTERDAY, CORN01, 10);
        UUID closed = load(YESTERDAY, CORN02, 10);
        ticket(closed, YESTERDAY, "3150");
        harvest(YESTERDAY, NAPIER, "3", "crate", PICKER, null);
        // Drain so `closed` has an accepted result matching its load and ticket before the daily tick.
        drain();

        scheduler.tick();
        assertEquals(List.of(YESTERDAY), pending(TRIP, open));
        assertEquals(List.of(), pending(TRIP, closed));
        for (UUID zone : List.of(CORN01, CORN02, NAPIER)) assertEquals(List.of(TODAY), pending(BLOCK, zone));
        assertEquals(0, scheduler.tick());
        jdbc.update("update calc_jobs set status = 'done' where status = 'pending'");
        assertEquals(0, scheduler.tick(), "once a day, also after the jobs have run");

        // created_at is the database's real clock, ahead of the test clock: backdate it to see the next day
        jdbc.update("update calc_jobs set created_at = ?::timestamptz", local(TODAY, "12:00").toString());
        clock.now = local(TODAY.plusDays(1), "12:00");
        scheduler.tick();
        assertEquals(List.of(YESTERDAY), pending(TRIP, open));
        assertEquals(List.of(TODAY.plusDays(1)), pending(BLOCK, CORN01));
    }

    @Test
    void scheduler_recoversATicketedTripWhoseJobFailed() {
        start(START);
        UUID load = gapTrip(YESTERDAY, CORN01);
        jdbc.update("update calc_jobs set status = 'failed' where status = 'pending'");

        scheduler.tick();
        assertEquals(List.of(YESTERDAY), pending(TRIP, load));
        drain();
        assertTrue(live("HARVEST_WEIGHT_GAP"));
    }

    /** The ticket's own job was lost after the trip had been calculated without it. */
    @Test
    void scheduler_recalculatesATripWhoseTicketIsNewerThanItsResult() {
        start(START);
        weight(CORN01, "15");
        UUID load = load(YESTERDAY, CORN01, 410);
        drain();
        ticket(load, YESTERDAY, "8720");
        jdbc.update("update calc_jobs set status = 'failed' where status = 'pending'");

        scheduler.tick();
        assertEquals(List.of(YESTERDAY), pending(TRIP, load));
        drain();
        assertTrue(live("HARVEST_WEIGHT_GAP"));
    }

    @Test
    void scheduler_queuesLiveAlerts_andLeavesUpToDateTripsAlone() {
        start(START);
        UUID gap = gapTrip(YESTERDAY, CORN01);
        weight(CORN02, "15");
        UUID fine = load(YESTERDAY, CORN02, 100);
        ticket(fine, YESTERDAY, "4500");
        drain();

        scheduler.tick();
        assertEquals(List.of(YESTERDAY), pending(TRIP, gap), "live alert");
        assertEquals(List.of(), pending(TRIP, fine), "ticketed, calculated, nothing open");
    }

    @Test
    void scheduler_queuesAVoidedRecordWhoseAlertIsStillLive() {
        start(START);
        UUID load = gapTrip(YESTERDAY, CORN01);
        drain();
        saveLoad(YESTERDAY, CORN01, 410, SUPERVISOR, load, true);
        jdbc.update("update calc_jobs set status = 'failed' where status = 'pending'");

        scheduler.tick();
        assertEquals(List.of(YESTERDAY), pending(TRIP, load));
        assertEquals(List.of(TODAY), pending(BLOCK, CORN01), "the block has no records left, only its alert");
        drain();
        assertFalse(live("HARVEST_WEIGHT_GAP"));
        assertFalse(live("HARVEST_OVERLOADED"));
    }

    @Test
    void loadDatedJustAfterMidnight_isCalculated() {
        start(START);
        clock.now = local(TODAY, "23:58");
        UUID load = UUID.randomUUID();
        records.addLoad(FARM, new TruckLoadRequest(load, "B 1 AB", "Driver", List.of(new LoadLine(CORN01, 10)),
                local(TODAY.plusDays(1), "00:01").atOffset(ZoneOffset.UTC), null, false), CREW);
        drain();
        trip(load, TODAY.plusDays(1));
    }

    @Test
    void notCollected_isReducedAndClosedByWriteOffs() {
        start(START);
        harvest(TODAY.minusDays(5), CORN01, "10", "bunch", PICKER, null);
        drain();
        assertTrue(live("HARVEST_NOT_COLLECTED"));

        writeOff(CORN01, "4");
        drain();
        CalculationResult partly = latest(BLOCK, CORN01, TODAY);
        assertEquals(4, num(partly.getOutputs(), "writtenOff"), 1e-9);
        assertEquals(6, num(partly.getOutputs(), "overdueBunches"), 1e-9);
        assertTrue(live("HARVEST_NOT_COLLECTED"));

        writeOff(CORN01, "6");
        drain();
        assertFalse(live("HARVEST_NOT_COLLECTED"));
    }

    @Test
    void unplacedPalm_raisesNoOverload() {
        start(START);
        UUID block = jdbc.queryForObject("select block_id from zones where id = ?", UUID.class, CORN01);
        jdbc.update("insert into palm_harvest_entries (id, farm_id, block_id, zone_id, harvest_date, bunch_count,"
                        + " observed_at, recorded_by) values (?, ?, ?, null, ?::date, 50, ?::timestamptz, ?)",
                UUID.randomUUID(), FARM, block, TODAY.minusDays(5).toString(),
                local(TODAY.minusDays(5), "08:00").toString(), PICKER);
        load(TODAY.minusDays(4), CORN01, 20);
        drain();
        assertFalse(live("HARVEST_OVERLOADED"));
    }

    void writeOff(UUID zone, String bunches) {
        jdbc.update("insert into harvest_write_offs (id, farm_id, zone_id, bunches, reason, recorded_by, created_at)"
                        + " values (?,?,?,?,'rotten',?, ?::timestamptz)",
                UUID.randomUUID(), FARM, zone, bd(bunches), SUPERVISOR, local(TODAY, "11:00").toString());
        harvestJobs.block(FARM, zone);
    }

    /** A live alert of another module on the same zone. */
    UUID waterAlert(UUID zone) {
        UUID run = jdbc.queryForObject("""
                insert into calculation_runs (farm_id, zone_id, subject_type, subject_id, calc_date, module,
                                              calc_config_version_id, idempotency_key, status)
                select ?, ?, 'zone', ?, ?::date, 'water_balance', id, ?, 'completed' from calc_config_versions
                where module = 'water_balance' and version = 1 and organization_id is null returning id""", UUID.class,
                FARM, zone, zone, YESTERDAY.toString(), key());
        UUID alert = UUID.randomUUID();
        jdbc.update("""
                insert into anomaly_alerts (id, farm_id, zone_id, dedup_key, code, severity, message, first_seen_date,
                                            last_seen_date, opened_by_run_id, last_run_id)
                values (?, ?, ?, ?, 'WATER_STRESS', 'WARNING', 'm', ?::date, ?::date, ?, ?)""",
                alert, FARM, zone, zone + ":WATER_STRESS", YESTERDAY.toString(), YESTERDAY.toString(), run, run);
        return alert;
    }
}
