package com.bumi.agropastura.service;

import com.bumi.agropastura.dto.ApiDtos.AnomalyAlertDto;
import com.bumi.agropastura.entity.AnomalyAlert;
import com.bumi.agropastura.harvest.HarvestRecordService;
import com.bumi.agropastura.harvest.HarvestReviewService;
import com.bumi.agropastura.loss.LossDecisionService;
import com.bumi.agropastura.loss.LossDtos.LossDecisionRequest;
import com.bumi.agropastura.mapper.AnomalyAlertMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class HarvestReviewTest extends FieldModulesTestBase {

    static final UUID ORG = UUID.fromString("a0000000-0000-0000-0000-000000000001");
    static final LocalDate TODAY = LocalDate.of(2026, 6, 10), YESTERDAY = TODAY.minusDays(1),
            START = TODAY.minusDays(9);
    static final UUID CREW = UUID.fromString("b0000000-0000-0000-0000-000000000004");
    static final UUID PICKER = UUID.fromString("b0000000-0000-0000-0000-000000000005");
    static final UUID SUPERVISOR = UUID.fromString("b0000000-0000-0000-0000-000000000003");

    @Autowired HarvestRecordService records;
    @Autowired HarvestReviewService review;
    @Autowired LossDecisionService decisions;
    @Autowired AlertService alertService;
    @Autowired AnomalyAlertMapper alertMapper;

    @BeforeEach
    void enableModule() {
        clock.now = local(TODAY, "12:00");
        jdbc.update("update org_module_configs set enabled = true where organization_id = ?::uuid"
                + " and module_key = 'crop_plantation'", ORG);
        jdbc.update("insert into harvest_settings (id, farm_id, start_date, recorded_by) values (?, ?, ?::date, ?)",
                UUID.randomUUID(), FARM, START.toString(), SUPERVISOR);
    }

    @Test
    void reviewedGap_staysClosed() {
        UUID load = gapTrip(YESTERDAY, CORN01, "8720");
        drain();
        AnomalyAlert alert = liveAlert("HARVEST_WEIGHT_GAP", load);
        review.resolve(alert, SUPERVISOR, "spill: fell on road");
        drain();
        assertNull(liveAlertOrNull("HARVEST_WEIGHT_GAP", load));
    }

    @Test
    void changedFacts_raiseAgain() {
        UUID load = gapTrip(YESTERDAY, CORN01, "8720");
        drain();
        AnomalyAlert alert = liveAlert("HARVEST_WEIGHT_GAP", load);
        UUID firstTicket = jdbc.queryForObject("select id from current_mill_tickets where load_root_id = ?",
                UUID.class, load);
        UUID mill = jdbc.queryForObject("select mill_id from mill_tickets where id = ?", UUID.class, firstTicket);
        review.resolve(alert, SUPERVISOR, "spill: fell on road");

        // Correct net weight to another gap value (gross 8500 - tare 3000 = 5500)
        records.addTicket(FARM, new com.bumi.agropastura.harvest.HarvestDtos.MillTicketRequest(
                UUID.randomUUID(), load, mill, "T-" + UUID.randomUUID().toString().substring(0, 6),
                bd("8500"), bd("3000"), null, local(YESTERDAY, "15:00").atOffset(ZoneOffset.UTC), firstTicket, false),
                SUPERVISOR);
        drain();
        assertNotNull(liveAlertOrNull("HARVEST_WEIGHT_GAP", load));
    }

    @Test
    void newOverloadedDay_raisesAgain() {
        load(TODAY.minusDays(4), CORN01, 10);
        drain();
        AnomalyAlert alert = liveAlert("HARVEST_OVERLOADED", CORN01);
        review.resolve(alert, SUPERVISOR, "miscount: wrong tally");
        drain();
        assertNull(liveAlertOrNull("HARVEST_OVERLOADED", CORN01));

        // Add another overloaded day
        load(TODAY.minusDays(3), CORN01, 15);
        drain();
        assertNotNull(liveAlertOrNull("HARVEST_OVERLOADED", CORN01));
    }

    @Test
    void costlyWriteOffIsFlaggedForSignOff() {
        jdbc.update("insert into loss_rules (organization_id, loss_type, enabled, min_quantity, updated_by)"
                + " values (?, 'harvest_writeoff', true, 10, ?)", ORG, SUPERVISOR);
        harvest(TODAY.minusDays(5), CORN01, "25", "bunch", PICKER, null);
        load(TODAY.minusDays(4), CORN01, 15);
        drain();
        review.resolve(liveAlert("HARVEST_NOT_COLLECTED", CORN01), SUPERVISOR, "rotten: spoiled in rain");

        assertEquals(1, jdbc.queryForObject("select count(*) from loss_reviews r join harvest_write_offs w"
                + " on w.id = r.record_id where r.loss_type = 'harvest_writeoff' and r.quantity = 10"
                + " and r.subject_id = ?", Integer.class, CORN01));
    }

    @Test
    void rejectHarvestMakesBunchesWaitAndAlertReturn() {
        jdbc.update("insert into loss_rules (organization_id, loss_type, enabled, min_quantity, updated_by)"
                + " values (?, 'harvest_writeoff', true, 10, ?)", ORG, SUPERVISOR);
        harvest(TODAY.minusDays(5), CORN01, "25", "bunch", PICKER, null);
        load(TODAY.minusDays(4), CORN01, 15);
        drain();
        review.resolve(liveAlert("HARVEST_NOT_COLLECTED", CORN01), SUPERVISOR, "rotten: spoiled in rain");
        drain();
        assertNull(liveAlertOrNull("HARVEST_NOT_COLLECTED", CORN01));

        UUID flagged = jdbc.queryForObject("select id from loss_reviews where subject_id = ?", UUID.class, CORN01);
        decisions.decide(FARM, flagged, new LossDecisionRequest("rejected", "bunches are still there", null, null, null, null), SUPERVISOR);
        drain();
        AnomalyAlert back = liveAlert("HARVEST_NOT_COLLECTED", CORN01);
        assertEquals(10.0, ((Number) back.getDetails().get("overdueBunches")).doubleValue(), 0.01);

        // the bunches that wait again can be written off again
        review.resolve(back, SUPERVISOR, "rotten: checked on site");
        drain();
        assertNull(liveAlertOrNull("HARVEST_NOT_COLLECTED", CORN01));
        assertEquals(2, jdbc.queryForObject("select count(*) from loss_reviews where subject_id = ?",
                Integer.class, CORN01));
    }

    @Test
    void closingNotCollected_writesOff() {
        harvest(TODAY.minusDays(5), CORN01, "25", "bunch", PICKER, null);
        load(TODAY.minusDays(4), CORN01, 15);
        drain();
        AnomalyAlert alert = liveAlert("HARVEST_NOT_COLLECTED", CORN01);
        review.resolve(alert, SUPERVISOR, "rotten: spoiled in rain");
        drain();

        assertEquals(1, jdbc.queryForObject("select count(*) from harvest_write_offs where alert_id = ?",
                Integer.class, alert.getId()));
        assertEquals(0, bd("10").compareTo(jdbc.queryForObject(
                "select bunches from harvest_write_offs where alert_id = ?",
                java.math.BigDecimal.class, alert.getId())));
        assertNull(liveAlertOrNull("HARVEST_NOT_COLLECTED", CORN01));
    }

    @Test
    void liveAlertIsNeverBlocked() {
        UUID load = gapTrip(YESTERDAY, CORN01, "8720");
        drain();
        AnomalyAlert a1 = liveAlert("HARVEST_WEIGHT_GAP", load);
        UUID t1 = jdbc.queryForObject("select id from current_mill_tickets where load_root_id = ?", UUID.class, load);
        UUID mill = jdbc.queryForObject("select mill_id from mill_tickets where id = ?", UUID.class, t1);
        review.resolve(a1, SUPERVISOR, "spill");

        // Facts move to B (live alert opens)
        UUID t2 = UUID.randomUUID();
        records.addTicket(FARM, new com.bumi.agropastura.harvest.HarvestDtos.MillTicketRequest(
                t2, load, mill, "T2", bd("8500"), bd("3000"), null,
                local(YESTERDAY, "15:00").atOffset(ZoneOffset.UTC), t1, false), SUPERVISOR);
        drain();
        assertNotNull(liveAlertOrNull("HARVEST_WEIGHT_GAP", load));

        // Facts move back to A while alert is live: live alert must be updated, not left with B's netKg
        UUID t3 = UUID.randomUUID();
        records.addTicket(FARM, new com.bumi.agropastura.harvest.HarvestDtos.MillTicketRequest(
                t3, load, mill, "T3", bd("8720"), bd("3000"), null,
                local(YESTERDAY, "16:00").atOffset(ZoneOffset.UTC), t2, false), SUPERVISOR);
        drain();
        AnomalyAlert live = liveAlert("HARVEST_WEIGHT_GAP", load);
        assertEquals(5720.0, ((Number) live.getDetails().get("netKg")).doubleValue(), 0.01);
    }

    @Test
    void reasonIsRequired() {
        UUID load = gapTrip(YESTERDAY, CORN01, "8720");
        drain();
        AnomalyAlert alert = liveAlert("HARVEST_WEIGHT_GAP", load);
        assertThrows(IllegalArgumentException.class, () -> review.resolve(alert, SUPERVISOR, "   "));
        AnomalyAlertDto resolved = review.resolve(alert, SUPERVISOR, "fell off");
        assertEquals("RESOLVED", resolved.status());
        String storedReason = jdbc.queryForObject(
                "select reason from alert_transitions where alert_id = ? and to_status = 'RESOLVED'",
                String.class, alert.getId());
        assertEquals("other: fell off", storedReason);
    }

    UUID gapTrip(java.time.LocalDate day, UUID zone, String gross) {
        UUID w = UUID.randomUUID();
        jdbc.update("insert into bunch_weights (id, farm_id, zone_id, avg_kg, sample_bunches, effective_from, recorded_by)"
                + " values (?, ?, ?, 15, 20, ?::date, ?)", w, FARM, zone, START.toString(), SUPERVISOR);
        UUID load = load(day, zone, 410);
        UUID mill = UUID.randomUUID();
        jdbc.update("insert into mills (id, farm_id, name, recorded_by) values (?, ?, ?, ?)",
                mill, FARM, "Mill-" + mill, SUPERVISOR);
        records.addTicket(FARM, new com.bumi.agropastura.harvest.HarvestDtos.MillTicketRequest(
                UUID.randomUUID(), load, mill, "T-" + mill.toString().substring(0, 6),
                bd(gross), bd("3000"), null, local(day, "14:00").atOffset(ZoneOffset.UTC), null, false), CREW);
        return load;
    }

    UUID load(java.time.LocalDate day, UUID zone, int bunches) {
        UUID id = UUID.randomUUID();
        records.addLoad(FARM, new com.bumi.agropastura.harvest.HarvestDtos.TruckLoadRequest(
                id, "B 1 AB", "Driver",
                List.of(new com.bumi.agropastura.harvest.HarvestDtos.LoadLine(zone, bunches)),
                local(day, "12:00").atOffset(ZoneOffset.UTC), null, false), CREW);
        return id;
    }

    void harvest(java.time.LocalDate day, UUID zone, String qty, String uom, UUID user, UUID correctsId) {
        jdbc.update("insert into harvest_reports (id, farm_id, zone_id, quantity, uom, observed_at, recorded_by, corrects_id)"
                + " values (?, ?, ?, ?, ?, ?::timestamptz, ?, ?)",
                UUID.randomUUID(), FARM, zone, bd(qty), uom, local(day, "08:00").toString(), user, correctsId);
        jdbc.update("insert into calc_jobs (farm_id, module_key, subject_type, subject_id, period_date, origin_date, reason)"
                + " values (?, 'harvest.block', 'zone', ?, ?::date, ?::date, 'late_data')",
                FARM, zone, TODAY.toString(), TODAY.toString());
    }

    AnomalyAlert liveAlert(String code, UUID subject) {
        AnomalyAlert a = liveAlertOrNull(code, subject);
        assertNotNull(a, "expected live alert " + code + " for " + subject);
        return a;
    }

    AnomalyAlert liveAlertOrNull(String code, UUID subject) {
        List<AnomalyAlert> found = alertMapper.selectList(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<AnomalyAlert>()
                        .eq(AnomalyAlert::getDedupKey, subject + ":" + code)
                        .in(AnomalyAlert::getStatus, "OPEN", "ACKNOWLEDGED"));
        return found.isEmpty() ? null : found.get(0);
    }
}
