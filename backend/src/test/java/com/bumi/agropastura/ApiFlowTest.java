package com.bumi.agropastura;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.dto.ApiDtos.*;
import com.bumi.agropastura.entity.*;
import com.bumi.agropastura.mapper.*;
import com.bumi.agropastura.service.AlertService;
import com.bumi.agropastura.service.InputService;
import com.bumi.agropastura.service.RunService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end against a scratch Postgres with 001_v1_schema.sql applied (and an auth.users table).
 * Skipped unless BUMI_IT_DB_URL / _USER / _PASSWORD are set. Rolls back.
 */
@SpringBootTest(properties = "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456")
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class ApiFlowTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired RunService runs;
    @Autowired InputService inputs;
    @Autowired AlertService alertService;
    @Autowired OrganizationMapper orgs;
    @Autowired FarmMapper farms;
    @Autowired ZoneMapper zones;
    @Autowired BatchMapper batches;
    @Autowired SoilProfileMapper soils;
    @Autowired SoilProfileVersionMapper soilVersions;
    @Autowired CropProfileMapper crops;
    @Autowired CropProfileVersionMapper cropVersions;
    @Autowired OrganizationMembershipMapper orgMembers;
    @Autowired FarmMembershipMapper farmMembers;
    @Autowired CalculationRunMapper runRows;
    @Autowired WaterBalanceSnapshotMapper snapshots;
    @Autowired AnomalyAlertMapper alerts;
    @Autowired com.bumi.agropastura.platform.ZoneAttributeService zoneAttributeService;

    Organization org; Farm farm, farm2; Zone zone, zone2;
    final UUID supervisor = UUID.randomUUID(), operator = UUID.randomUUID(), stranger = UUID.randomUUID(),
            otherSupervisor = UUID.randomUUID(), owner = UUID.randomUUID();

    @BeforeEach
    void fixtures() {
        for (UUID u : List.of(supervisor, operator, stranger, otherSupervisor, owner)) jdbc.update("insert into auth.users(id) values (?)", u);
        org = new Organization(); org.setName("T"); orgs.insert(org);
        farm = new Farm(); farm.setOrganizationId(org.getId()); farm.setCode("F"); farm.setName("Farm"); farms.insert(farm);
        member(supervisor, "supervisor"); member(operator, "field_operator");
        OrganizationMembership ow = new OrganizationMembership();
        ow.setOrganizationId(org.getId()); ow.setUserId(owner); ow.setRole("owner"); orgMembers.insert(ow);

        farm2 = new Farm(); farm2.setOrganizationId(org.getId()); farm2.setCode("F2"); farm2.setName("Farm Two"); farms.insert(farm2);
        OrganizationMembership om2 = new OrganizationMembership();
        om2.setOrganizationId(org.getId()); om2.setUserId(otherSupervisor); om2.setRole("supervisor"); orgMembers.insert(om2);
        FarmMembership fm2 = new FarmMembership();
        fm2.setFarmId(farm2.getId()); fm2.setUserId(otherSupervisor); fm2.setRole("supervisor"); farmMembers.insert(fm2);

        SoilProfile loam = soils.selectOne(new LambdaQueryWrapper<SoilProfile>().eq(SoilProfile::getCode, "loam"));
        SoilProfileVersion sv = soilVersions.selectOne(new LambdaQueryWrapper<SoilProfileVersion>()
                .eq(SoilProfileVersion::getSoilProfileId, loam.getId()));
        zone = new Zone(); zone.setFarmId(farm.getId()); zone.setCode("Z"); zone.setName("Z");
        zone.setAreaM2(new BigDecimal("1000")); zone.setSoilProfileVersionId(sv.getId()); zones.insert(zone);

        CropProfile corn = crops.selectOne(new LambdaQueryWrapper<CropProfile>().eq(CropProfile::getCode, "CORN"));
        Batch b = new Batch(); b.setFarmId(farm.getId()); b.setZoneId(zone.getId()); b.setSubareaKey("");
        b.setCropProfileVersionId(cropVersions.selectOne(new LambdaQueryWrapper<CropProfileVersion>()
                .eq(CropProfileVersion::getCropProfileId, corn.getId())).getId());
        b.setStatus("active"); b.setStartDate(LocalDate.of(2026, 1, 1)); b.setStage("growing"); batches.insert(b);

        zone2 = new Zone(); zone2.setFarmId(farm2.getId()); zone2.setCode("Z2"); zone2.setName("Z2");
        zone2.setAreaM2(new BigDecimal("500")); zone2.setSoilProfileVersionId(sv.getId()); zones.insert(zone2);

        StorageBaselineRequest base = new StorageBaselineRequest(zone.getId(), LocalDate.of(2026, 3, 1),
                new BigDecimal("140"), "manual", "measured");
        inputs.saveBaseline(zone, base, supervisor);
    }

    private void member(UUID user, String role) {
        OrganizationMembership om = new OrganizationMembership();
        om.setOrganizationId(org.getId()); om.setUserId(user); om.setRole(role); orgMembers.insert(om);
        FarmMembership fm = new FarmMembership();
        fm.setFarmId(farm.getId()); fm.setUserId(user); fm.setRole(role); farmMembers.insert(fm);
    }

    private void reading(LocalDate d, Double rain, double et0) {
        BigDecimal r = rain == null ? null : BigDecimal.valueOf(rain);
        inputs.saveReading(zone, new ReadingRequest(zone.getId(), d,
                r, "manual", rain == null ? "missing" : "measured",
                new BigDecimal("30"), "manual", "measured",
                BigDecimal.valueOf(et0), "manual", "measured", null, null, null), supervisor);
    }

    private RunResultDto run(LocalDate d, String key) {
        return runs.run(zone, d, key, supervisor);
    }

    private static final LocalDate D1 = LocalDate.of(2026, 3, 1), D2 = D1.plusDays(1), D3 = D1.plusDays(2),
            D4 = D1.plusDays(3), D5 = D1.plusDays(4);

    @Test
    void waterRoutesRequireWaterScope() throws Exception {
        String plans = "/api/v1/farms/" + farm.getId() + "/irrigation-plans";
        jdbc.update("update farm_memberships set scopes = array['crop'] where farm_id = ? and user_id = ?",
                farm.getId(), operator);
        mvc.perform(get(plans).with(jwt().jwt(j -> j.subject(operator.toString()))))
                .andExpect(status().isForbidden());

        jdbc.update("update farm_memberships set scopes = array['water'] where farm_id = ? and user_id = ?",
                farm.getId(), operator);
        mvc.perform(get(plans).with(jwt().jwt(j -> j.subject(operator.toString()))))
                .andExpect(status().isOk());
    }

    // ------------------------------------------------------------------ orchestration

    @Test
    void idempotency_incompleteDoesNotReplace_supersedes_andAlertsFollowTheLifecycle() {
        // day 1: complete. baseline 140 + eff rain 18 - etc 5.75 = 152.25 -> drain 2.25 -> 150
        reading(D1, 20.0, 5);
        RunResultDto r1 = run(D1, "k1");
        assertEquals("completed", r1.status());
        assertEquals(0, new BigDecimal("150.000").compareTo(r1.snapshot().closingMm()));
        assertTrue(r1.snapshot().latestAccepted());

        RunResultDto replay = run(D1, "k1");
        assertTrue(replay.replayed());
        assertEquals(r1.runId(), replay.runId());
        assertEquals(1, runRows.selectCount(new LambdaQueryWrapper<CalculationRun>().eq(CalculationRun::getZoneId, zone.getId())));
        assertThrows(IllegalArgumentException.class, () -> run(D2, "k1"), "same key, different date");

        // day 2: rainfall missing -> incomplete; day-1 snapshot stays the latest accepted
        reading(D2, null, 6);
        RunResultDto r2 = run(D2, "k2");
        assertEquals("incomplete", r2.status());
        assertEquals("incomplete", r2.snapshot().acceptanceStatus());
        assertNull(r2.snapshot().closingMm());
        assertFalse(r2.snapshot().latestAccepted());
        assertTrue(r2.openAlerts().stream().anyMatch(a -> a.code().equals("DATA_INCOMPLETE")));
        assertTrue(snapshots.selectOne(new LambdaQueryWrapper<WaterBalanceSnapshot>()
                .eq(WaterBalanceSnapshot::getRunId, r1.runId())).getIsLatestAccepted());

        // correction = new reading revision; rerun supersedes the incomplete run and auto-resolves DATA_INCOMPLETE
        reading(D2, 0.0, 6);
        assertEquals(2, jdbc.queryForObject("select count(*) from field_readings where zone_id=? and reading_date=?",
                Integer.class, zone.getId(), D2));
        assertEquals(1, jdbc.queryForObject("select count(*) from field_readings where zone_id=? and reading_date=? and is_current",
                Integer.class, zone.getId(), D2));
        RunResultDto r2b = run(D2, "k2b");
        assertEquals("completed", r2b.status());
        assertEquals(r2.runId(), r2b.supersedesRunId());
        assertEquals(0, new BigDecimal("143.100").compareTo(r2b.snapshot().closingMm())); // 150 - 6*1.15
        assertTrue(r2b.openAlerts().stream().noneMatch(a -> a.code().equals("DATA_INCOMPLETE")));
        assertEquals("RESOLVED", alerts.selectOne(new LambdaQueryWrapper<AnomalyAlert>()
                .eq(AnomalyAlert::getCode, "DATA_INCOMPLETE").eq(AnomalyAlert::getZoneId, zone.getId())).getStatus());
        assertEquals(2, jdbc.queryForObject("select count(*) from alert_transitions t join anomaly_alerts a on a.id=t.alert_id where a.code='DATA_INCOMPLETE'", Integer.class));

        // day 3: huge ET -> CRITICAL; acknowledge; day 4 repeats -> stays ACKNOWLEDGED, counter up, no duplicate
        reading(D3, 0.0, 100);
        RunResultDto r3 = run(D3, "k3");
        AnomalyAlertDto crit = r3.openAlerts().stream().filter(a -> a.code().equals("BELOW_WILTING_POINT")).findFirst().orElseThrow();
        assertEquals("CRITICAL", crit.severity());
        assertEquals("ACKNOWLEDGED", alertService.transition(crit.id(), "ACKNOWLEDGED", supervisor, "seen").status());
        reading(D4, 0.0, 1);
        RunResultDto r4 = run(D4, "k4");
        AnomalyAlertDto still = r4.openAlerts().stream().filter(a -> a.code().equals("BELOW_WILTING_POINT")).findFirst().orElseThrow();
        assertEquals(crit.id(), still.id());
        assertEquals("ACKNOWLEDGED", still.status());
        assertEquals(2, still.occurrenceCount());
        assertEquals(1, alerts.selectCount(new LambdaQueryWrapper<AnomalyAlert>().eq(AnomalyAlert::getCode, "BELOW_WILTING_POINT")));

        // day 5: soaking rain clears it -> auto-resolved from ACKNOWLEDGED by the system
        reading(D5, 200.0, 1);
        RunResultDto r5 = run(D5, "k5");
        assertTrue(r5.openAlerts().stream().noneMatch(a -> a.code().equals("BELOW_WILTING_POINT")));
        assertEquals("RESOLVED", alerts.selectById(crit.id()).getStatus());
        assertThrows(Exception.class, () -> alertService.transition(crit.id(), "ACKNOWLEDGED", supervisor, null));

        // rerun of day 1 with a new key: new latest, old demoted, exactly one latest per day
        RunResultDto r1b = run(D1, "k1b");
        assertEquals(r1.runId(), r1b.supersedesRunId());
        assertEquals(1, jdbc.queryForObject("select count(*) from water_balance_snapshots where zone_id=? and snapshot_date=? and is_latest_accepted",
                Integer.class, zone.getId(), D1));
        // lineage rows exist for the run
        assertTrue(jdbc.queryForObject("select count(*) from run_input_refs where run_id=?", Integer.class, r1b.runId()) >= 5);
    }

    @Test
    void noActiveBatch_isAFailedRun_withoutSnapshot() {
        RunResultDto r = run(LocalDate.of(2025, 12, 1), "kf"); // before the batch starts
        assertEquals("failed", r.status());
        assertNull(r.snapshot());
        assertNotNull(r.errorDetail());
        assertEquals(0, snapshots.selectCount(new LambdaQueryWrapper<WaterBalanceSnapshot>().eq(WaterBalanceSnapshot::getRunId, r.runId())));
    }

    @Test
    void plannedButUnloggedIrrigation_leavesRunIncomplete_untilEventLogged() {
        reading(D1, 0.0, 5);
        inputs.savePlan(zone, new IrrigationPlanRequest(zone.getId(), null, D1, new BigDecimal("10"), null), supervisor, false);
        assertEquals("incomplete", run(D1, "p1").status());
        // metered 10 000 L on 1000 m2 = 10 mm
        IrrigationLine line = new IrrigationLine();
        line.setFarmId(farm.getId()); line.setCode("L"); line.setName("L"); line.setFlowRateLMin(new BigDecimal("100"));
        jdbc.update("insert into irrigation_lines(id,farm_id,code,name,flow_rate_l_min) values (?,?,?,?,?)",
                line.getId(), farm.getId(), "L", "L", 100);
        inputs.saveEvent(zone, new IrrigationEventRequest(zone.getId(), line.getId(), null, D1, new BigDecimal("100"),
                new BigDecimal("10000"), "manual", "measured"), operator);
        RunResultDto r = run(D1, "p2");
        assertEquals("completed", r.status());
        assertEquals(0, new BigDecimal("10.000").compareTo(r.snapshot().actualIrrigationMm()));
        assertEquals(0, new BigDecimal("10.000").compareTo(r.snapshot().plannedIrrigationMm()));
    }

    private static org.springframework.test.web.servlet.request.RequestPostProcessor as(UUID u) {
        return jwt().jwt(j -> j.subject(u.toString()).audience(List.of("authenticated")));
    }

    // ------------------------------------------------------------------ run-lifecycle guarantees

    @Test
    void rerun_keepsPriorSnapshotRow_andFailedRunKeepsLatestAccepted() {
        reading(D1, 20.0, 5);
        RunResultDto r1 = run(D1, "a1");
        WaterBalanceSnapshot before = snapshots.selectById(r1.snapshot().id());

        RunResultDto r1b = run(D1, "a1b");
        WaterBalanceSnapshot after = snapshots.selectById(r1.snapshot().id());
        assertNotNull(after, "prior snapshot row must survive a rerun");
        assertEquals(0, before.getClosingMm().compareTo(after.getClosingMm()));
        assertEquals(before.getCalculationTraceJson(), after.getCalculationTraceJson());
        assertFalse(after.getIsLatestAccepted(), "only the flag is demoted");
        assertTrue(snapshots.selectById(r1b.snapshot().id()).getIsLatestAccepted());
        assertEquals(2, snapshots.selectCount(new LambdaQueryWrapper<WaterBalanceSnapshot>()
                .eq(WaterBalanceSnapshot::getZoneId, zone.getId()).eq(WaterBalanceSnapshot::getSnapshotDate, D1)));

        // an incomplete rerun of the same day must not take the flag either
        reading(D1, null, 5);
        RunResultDto inc = run(D1, "a1c");
        assertEquals("incomplete", inc.status());
        assertTrue(snapshots.selectById(r1b.snapshot().id()).getIsLatestAccepted());
        assertFalse(snapshots.selectById(inc.snapshot().id()).getIsLatestAccepted());

        // failed run (batch ended): recorded, no snapshot, latest accepted untouched
        jdbc.update("update batches set end_date=? where zone_id=?", D2, zone.getId());
        RunResultDto failed = run(D2, "a2");
        assertEquals("failed", failed.status());
        assertEquals(1, runRows.selectCount(new LambdaQueryWrapper<CalculationRun>().eq(CalculationRun::getId, failed.runId())));
        assertEquals(1, jdbc.queryForObject("select count(*) from water_balance_snapshots where zone_id=? and snapshot_date=? and is_latest_accepted",
                Integer.class, zone.getId(), D1));
        assertEquals(0, jdbc.queryForObject("select count(*) from water_balance_snapshots where run_id=?", Integer.class, failed.runId()));
    }

    // ------------------------------------------------------------------ batch overlap guard (btree_gist)

    private Batch batch(String sub, String status, LocalDate start, LocalDate end) {
        Batch b = new Batch(); b.setFarmId(farm.getId()); b.setZoneId(zone.getId()); b.setSubareaKey(sub);
        b.setCropProfileVersionId(cropVersions.selectList(null).get(0).getId());
        b.setStatus(status); b.setStartDate(start); b.setEndDate(end); b.setStage("growing");
        return b;
    }

    @Test
    void batchOverlap_allowedCases() {
        // fixture batch: whole zone, active, from 2026-01-01 open-ended. Different subarea is independent:
        batches.insert(batch("north", "active", LocalDate.of(2026, 1, 1), null));
        // closed/cancelled batches never block
        batches.insert(batch("", "closed", LocalDate.of(2025, 1, 1), LocalDate.of(2025, 12, 1)));
        batches.insert(batch("", "cancelled", LocalDate.of(2026, 2, 1), LocalDate.of(2026, 3, 1)));
        // adjacent-by-one-day on another subarea: end date is exclusive
        batches.insert(batch("south", "active", LocalDate.of(2026, 1, 1), LocalDate.of(2026, 2, 1)));
        batches.insert(batch("south", "planned", LocalDate.of(2026, 2, 1), null));
        assertEquals(6, batches.selectCount(new LambdaQueryWrapper<Batch>().eq(Batch::getZoneId, zone.getId())));
    }

    @Test
    void batchOverlap_activeVsPlanned_isRejectedByTheDatabase() {
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> batches.insert(batch("", "planned", LocalDate.of(2026, 5, 1), LocalDate.of(2026, 9, 1))));
    }

    @Test
    void batchOverlap_plannedVsPlanned_isRejectedByTheDatabase() {
        batches.insert(batch("p", "planned", LocalDate.of(2026, 5, 1), LocalDate.of(2026, 9, 1)));
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> batches.insert(batch("p", "active", LocalDate.of(2026, 8, 31), null)));
    }

    // ------------------------------------------------------------------ HTTP: tenant / farm isolation, 401 / 403

    private String zonesUrl(Farm f, Zone z) { return "/api/v1/farms/" + f.getId() + "/zones/" + z.getId() + "/snapshots"; }
    private String farmUrl(Farm f, String tail) { return "/api/v1/farms/" + f.getId() + tail; }
    private String runBody(Zone z) { return "{\"zoneId\":\"" + z.getId() + "\",\"date\":\"2026-03-01\"}"; }

    @Test
    void http_401_withoutToken_onEveryFarmRoute() throws Exception {
        mvc.perform(get("/api/v1/farms")).andExpect(status().isUnauthorized());
        mvc.perform(get(farmUrl(farm, "/zones"))).andExpect(status().isUnauthorized());
        mvc.perform(get(farmUrl(farm, "/alerts"))).andExpect(status().isUnauthorized());
        mvc.perform(post(farmUrl(farm, "/runs")).header("Idempotency-Key", "x").contentType(MediaType.APPLICATION_JSON)
                .content(runBody(zone))).andExpect(status().isUnauthorized());
    }

    @Test
    void http_farmList_showsOnlyMyFarms_withMyRole() throws Exception {
        mvc.perform(get("/api/v1/farms").with(as(operator)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].role").value("field_operator"));
        mvc.perform(get("/api/v1/farms").with(as(supervisor))).andExpect(jsonPath("$[0].role").value("supervisor"));
        mvc.perform(get("/api/v1/farms").with(as(owner))).andExpect(jsonPath("$.length()").value(2));
        mvc.perform(get("/api/v1/farms").with(as(otherSupervisor))).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].name").value("Farm Two"));
        mvc.perform(get("/api/v1/farms").with(as(stranger))).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void http_crossFarmAndCrossTenant_areDenied() throws Exception {
        // not a member of that farm
        mvc.perform(get(zonesUrl(farm, zone)).with(as(otherSupervisor))).andExpect(status().isForbidden());
        mvc.perform(get(farmUrl(farm, "/zones")).with(as(otherSupervisor))).andExpect(status().isForbidden());
        mvc.perform(get(farmUrl(farm, "/alerts")).with(as(stranger))).andExpect(status().isForbidden());
        // member of farm A, asking for a zone of farm B through farm A's URL, or through B's URL
        mvc.perform(get(zonesUrl(farm, zone2)).with(as(supervisor))).andExpect(status().isForbidden());
        mvc.perform(get(zonesUrl(farm2, zone2)).with(as(supervisor))).andExpect(status().isForbidden());
        // body zone that belongs to another farm than the URL farm
        mvc.perform(post(farmUrl(farm2, "/runs")).with(as(otherSupervisor)).header("Idempotency-Key", "c1")
                .contentType(MediaType.APPLICATION_JSON).content(runBody(zone))).andExpect(status().isForbidden());
        mvc.perform(post(farmUrl(farm, "/runs")).with(as(supervisor)).header("Idempotency-Key", "c2")
                .contentType(MediaType.APPLICATION_JSON).content(runBody(zone2))).andExpect(status().isForbidden());
        // unknown ids look the same as foreign ids
        mvc.perform(get(farmUrl(farm, "/zones/" + UUID.randomUUID() + "/snapshots")).with(as(supervisor)))
                .andExpect(status().isForbidden());
        // org owner sees both farms
        mvc.perform(get(zonesUrl(farm2, zone2)).with(as(owner))).andExpect(status().isOk());
    }

    @Test
    void http_roleBoundaries_operatorCannotRunPlanOrAck() throws Exception {
        String key = "rb";
        mvc.perform(get(zonesUrl(farm, zone)).with(as(operator))).andExpect(status().isOk());
        mvc.perform(post(farmUrl(farm, "/runs")).with(as(operator)).header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(runBody(zone))).andExpect(status().isForbidden());
        // an operator may propose a plan, but it waits for approval
        mvc.perform(post(farmUrl(farm, "/irrigation-plans")).with(as(operator)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"zoneId\":\"" + zone.getId() + "\",\"planDate\":\"2026-03-01\",\"plannedDepthMm\":5}"))
                .andExpect(status().isCreated());
        assertEquals("pending_approval", jdbc.queryForObject(
                "select status from irrigation_plans where zone_id = ? and created_by = ?", String.class, zone.getId(), operator));
        mvc.perform(post(farmUrl(farm, "/storage-baselines")).with(as(operator)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"zoneId\":\"" + zone.getId() + "\",\"asOfDate\":\"2026-03-01\",\"storageMm\":100,"
                        + "\"source\":\"manual\",\"quality\":\"measured\"}")).andExpect(status().isForbidden());
        // supervisor: header is mandatory; a day without a reading is an incomplete run, not a 500
        mvc.perform(post(farmUrl(farm, "/runs")).with(as(supervisor)).contentType(MediaType.APPLICATION_JSON).content(runBody(zone)))
                .andExpect(status().isBadRequest());
        mvc.perform(post(farmUrl(farm, "/runs")).with(as(supervisor)).header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(runBody(zone)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("incomplete"))
                .andExpect(jsonPath("$.snapshot.closingMm").doesNotExist());
    }

    @Test
    void http_alertAcknowledgeResolve_requireSupervisor_andStayInsideTheFarm() throws Exception {
        RunResultDto r = run(D1, "al1"); // no reading -> incomplete -> DATA_INCOMPLETE (OPEN)
        UUID alertId = r.openAlerts().stream().filter(a -> a.code().equals("DATA_INCOMPLETE")).findFirst().orElseThrow().id();
        String ack = farmUrl(farm, "/alerts/" + alertId + "/acknowledge");
        String res = farmUrl(farm, "/alerts/" + alertId + "/resolve");

        mvc.perform(post(ack)).andExpect(status().isUnauthorized());
        mvc.perform(post(ack).with(as(operator))).andExpect(status().isForbidden());
        mvc.perform(post(res).with(as(operator))).andExpect(status().isForbidden());
        mvc.perform(post(ack).with(as(stranger))).andExpect(status().isForbidden());
        mvc.perform(post(ack).with(as(otherSupervisor))).andExpect(status().isForbidden());           // other farm's supervisor, right URL
        mvc.perform(post(farmUrl(farm2, "/alerts/" + alertId + "/acknowledge")).with(as(otherSupervisor)))
                .andExpect(status().isForbidden());                                                    // own farm URL, foreign alert
        assertEquals("OPEN", alerts.selectById(alertId).getStatus(), "denied calls must not change state");

        mvc.perform(post(ack).with(as(supervisor)).contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"seen\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACKNOWLEDGED"));
        mvc.perform(post(ack).with(as(supervisor))).andExpect(status().isConflict());                  // ACK -> ACK not allowed
        mvc.perform(post(res).with(as(supervisor))).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("RESOLVED"));
        mvc.perform(post(res).with(as(supervisor))).andExpect(status().isConflict());                  // RESOLVED is terminal
        assertEquals(3, jdbc.queryForObject("select count(*) from alert_transitions where alert_id=?", Integer.class, alertId));
    }

    @Test
    void http_zeroWithMissingQuality_isRejected() throws Exception {
        String bad = "{\"zoneId\":\"" + zone.getId() + "\",\"readingDate\":\"2026-03-01\","
                + "\"rainfallMm\":0,\"rainfallSource\":\"manual\",\"rainfallQuality\":\"missing\","
                + "\"tempMaxSource\":\"manual\",\"tempMaxQuality\":\"missing\","
                + "\"et0Mm\":4,\"et0Source\":\"manual\",\"et0Quality\":\"measured\"}";
        mvc.perform(post(farmUrl(farm, "/readings")).with(as(operator)).contentType(MediaType.APPLICATION_JSON).content(bad))
                .andExpect(status().isBadRequest());
        String badEnum = bad.replace("\"rainfallQuality\":\"missing\"", "\"rainfallQuality\":\"MEASURED\"");
        mvc.perform(post(farmUrl(farm, "/readings")).with(as(operator)).contentType(MediaType.APPLICATION_JSON).content(badEnum))
                .andExpect(status().isBadRequest());
        String good = bad.replace("\"rainfallMm\":0,", "");
        mvc.perform(post(farmUrl(farm, "/readings")).with(as(operator)).contentType(MediaType.APPLICATION_JSON).content(good))
                .andExpect(status().isCreated());
    }

    @Test
    void http_corsPreflight_allowsTheViteOrigin_andIdempotencyKeyHeader() throws Exception {
        mvc.perform(options(farmUrl(farm, "/runs")).header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "authorization,content-type,idempotency-key"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"));
        mvc.perform(options(farmUrl(farm, "/runs")).header("Origin", "http://evil.example")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isForbidden());
    }

    @Test
    void noActuatorEndpoints_exist() throws Exception {
        for (String p : List.of("/api/v1/pumps/start", "/api/v1/valves/open", "/api/v1/actuators", farmUrl(farm, "/pumps/1/start"),
                farmUrl(farm, "/valves"), farmUrl(farm, "/actuators"))) {
            int code = mvc.perform(post(p).with(as(owner))).andReturn().getResponse().getStatus();
            assertTrue(code == 404 || code == 405, p + " must not exist, got " + code);
        }
    }

    @Test
    void zoneAttributes_resolveByDate_andOnlyManagersWrite() throws Exception {
        String body = "{\"zoneId\":\"" + zone.getId() + "\",\"effectiveFrom\":\"2026-03-01\",\"exposureIndex\":1.2,\"fCover\":0.4}";
        mvc.perform(post(farmUrl(farm, "/zone-attributes")).with(as(supervisor)).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        mvc.perform(post(farmUrl(farm, "/zone-attributes")).with(as(owner)).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());
        assertTrue(zoneAttributeService.resolve(zone.getId(), LocalDate.parse("2026-02-28")).isEmpty());
        assertEquals(0, new BigDecimal("1.2").compareTo(
                zoneAttributeService.resolve(zone.getId(), LocalDate.parse("2026-03-05")).orElseThrow().getExposureIndex()));
        mvc.perform(get(farmUrl(farm, "/zones/" + zone.getId() + "/attributes")).with(as(operator)))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].fCover").value(0.4));
        // last: a unique violation aborts the test's transaction
        mvc.perform(post(farmUrl(farm, "/zone-attributes")).with(as(owner)).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict());
    }

    @Test
    void lineAttributes_areManagerOnly_farmScoped_andVersioned() throws Exception {
        IrrigationLine line = new IrrigationLine();
        jdbc.update("insert into irrigation_lines(id,farm_id,code,name,flow_rate_l_min) values (?,?,?,?,?)",
                line.getId(), farm.getId(), "LX", "LX", 100);
        String url = farmUrl(farm, "/irrigation-line-attributes");
        String body = "{\"irrigationLineId\":\"" + line.getId() + "\",\"effectiveFrom\":\"2027-01-01\",\"method\":\"drip\",\"wettedFraction\":0.3}";
        mvc.perform(post(url).with(as(supervisor)).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        mvc.perform(post(url).with(as(owner)).contentType(MediaType.APPLICATION_JSON).content(body.replace("0.3", "1.5")))
                .andExpect(status().isBadRequest());
        mvc.perform(post(url).with(as(owner)).contentType(MediaType.APPLICATION_JSON)
                .content(body.replace(line.getId().toString(), UUID.randomUUID().toString()))).andExpect(status().isForbidden());
        mvc.perform(post(url).with(as(owner)).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());
        mvc.perform(get(farmUrl(farm, "/irrigation-lines/" + line.getId() + "/attributes")).with(as(operator)))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].wettedFraction").value(0.3))
                .andExpect(jsonPath("$[0].waterEcDsM").doesNotExist());
    }

    @Test
    void farmLocation_validatesRanges() throws Exception {
        mvc.perform(post(farmUrl(farm, "/location")).with(as(owner)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"latitude\":95,\"longitude\":110}")).andExpect(status().isBadRequest());
        mvc.perform(post(farmUrl(farm, "/location")).with(as(supervisor)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"latitude\":-6.9,\"longitude\":107.6}")).andExpect(status().isForbidden());
        mvc.perform(post(farmUrl(farm, "/location")).with(as(owner)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"latitude\":-6.9,\"longitude\":107.6,\"elevationM\":700}")).andExpect(status().isOk());
        mvc.perform(get("/api/v1/farms").with(as(owner)))
                .andExpect(jsonPath("$[?(@.id=='" + farm.getId() + "')].latitude").value(-6.9));
    }

    @Test
    void farmLocation_updatesOnlyGivenFields_andNeedsLatLngTogether() throws Exception {
        mvc.perform(post(farmUrl(farm, "/location")).with(as(owner)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"latitude\":-6.9,\"longitude\":107.6,\"elevationM\":700}")).andExpect(status().isOk());
        // elevation only: latitude/longitude keep their values
        mvc.perform(post(farmUrl(farm, "/location")).with(as(owner)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"elevationM\":750}")).andExpect(status().isOk());
        Map<String, Object> f = jdbc.queryForMap("select latitude, longitude, elevation_m from farms where id = ?", farm.getId());
        assertEquals(0, new java.math.BigDecimal("-6.9").compareTo((java.math.BigDecimal) f.get("latitude")));
        assertEquals(0, new java.math.BigDecimal("107.6").compareTo((java.math.BigDecimal) f.get("longitude")));
        assertEquals(0, new java.math.BigDecimal("750").compareTo((java.math.BigDecimal) f.get("elevation_m")));
        // lat/lng only: elevation kept
        mvc.perform(post(farmUrl(farm, "/location")).with(as(owner)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"latitude\":-7.0,\"longitude\":107.5}")).andExpect(status().isOk());
        f = jdbc.queryForMap("select latitude, elevation_m from farms where id = ?", farm.getId());
        assertEquals(0, new java.math.BigDecimal("-7.0").compareTo((java.math.BigDecimal) f.get("latitude")));
        assertEquals(0, new java.math.BigDecimal("750").compareTo((java.math.BigDecimal) f.get("elevation_m")));
        // one coordinate alone, or nothing at all: 400
        mvc.perform(post(farmUrl(farm, "/location")).with(as(owner)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"latitude\":-7.1}")).andExpect(status().isBadRequest());
        mvc.perform(post(farmUrl(farm, "/location")).with(as(owner)).contentType(MediaType.APPLICATION_JSON)
                .content("{}")).andExpect(status().isBadRequest());
    }

    @Test
    void run_withUnregisteredModuleVersion_failsNamingIt_andCreatesNoRun() {
        jdbc.update("""
                insert into calc_config_versions (module, version, config, effective_from, module_version)
                select module, 99, config, date '2026-03-01', 99 from calc_config_versions
                where module = 'water_balance' and version = 1""");
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> run(D1, "unregistered"));
        assertTrue(e.getMessage().contains("water_balance@99"), e.getMessage());
        assertEquals(0, jdbc.queryForObject("select count(*) from calculation_runs where zone_id = ?",
                Integer.class, zone.getId()));
    }

    @Test
    void http_unregisteredModuleVersion_is409WithACode() throws Exception {
        jdbc.update("""
                insert into calc_config_versions (module, version, config, effective_from, module_version)
                select module, 99, config, date '2026-03-01', 99 from calc_config_versions
                where module = 'water_balance' and version = 1""");
        mvc.perform(post(farmUrl(farm, "/runs")).with(as(supervisor)).header("Idempotency-Key", "unreg")
                        .contentType(MediaType.APPLICATION_JSON).content(runBody(zone)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("UNREGISTERED_MODULE_VERSION"));
    }

    @Test
    void http_runDetail_servesTheTraceBehindASnapshot_insideTheFarmOnly() throws Exception {
        reading(D1, 0.0, 5);
        RunResultDto r = run(D1, "detail");

        mvc.perform(get(farmUrl(farm, "/calculations/runs/" + r.runId())).with(as(operator)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.moduleKey").value("water_balance"))
                .andExpect(jsonPath("$.moduleVersion").value(1))
                .andExpect(jsonPath("$.subjectType").value("zone"))
                .andExpect(jsonPath("$.subjectId").value(zone.getId().toString()))
                .andExpect(jsonPath("$.calcDate").value(D1.toString()))
                .andExpect(jsonPath("$.status").value("completed"))
                .andExpect(jsonPath("$.outputs.closingMm").isNumber())
                .andExpect(jsonPath("$.traceVersion").value(1))
                .andExpect(jsonPath("$.traceSteps[0].step").isNotEmpty())
                .andExpect(jsonPath("$.inputRefs[0].refType").isNotEmpty())
                .andExpect(jsonPath("$.unconfirmedValues").value(true));
        mvc.perform(get(farmUrl(farm, "/zones")).with(as(operator)))
                .andExpect(jsonPath("$[0].latestRunId").value(r.runId().toString()));

        // another farm's run is not visible through mine, and neither is mine to them
        mvc.perform(get(farmUrl(farm2, "/calculations/runs/" + r.runId())).with(as(otherSupervisor)))
                .andExpect(status().isForbidden());
        mvc.perform(get(farmUrl(farm, "/calculations/runs/" + r.runId())).with(as(stranger)))
                .andExpect(status().isForbidden());
    }

    @Test
    void soilTests_checkTheRoleAndTheFarm() throws Exception {
        String body = """
                {"zoneId":"%s","sampleDate":"2026-03-01","ecEDsM":2.5,"source":"manual","quality":"measured"}""";
        String path = "/api/v1/farms/" + farm.getId();
        mvc.perform(post(path + "/soil-tests").with(jwt().jwt(j -> j.subject(supervisor.toString())))
                .contentType(MediaType.APPLICATION_JSON).content(body.formatted(zone.getId()))).andExpect(status().isCreated());
        mvc.perform(get(path + "/zones/" + zone.getId() + "/soil-tests").with(jwt().jwt(j -> j.subject(operator.toString()))))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].ecEDsM").value(2.5));
        for (UUID user : List.of(operator, stranger, otherSupervisor)) {
            mvc.perform(post(path + "/soil-tests").with(jwt().jwt(j -> j.subject(user.toString())))
                    .contentType(MediaType.APPLICATION_JSON).content(body.formatted(zone.getId()))).andExpect(status().isForbidden());
        }
        mvc.perform(get(path + "/zones/" + zone.getId() + "/soil-tests").with(jwt().jwt(j -> j.subject(stranger.toString()))))
                .andExpect(status().isForbidden());
        // another farm's zone, through the caller's own farm
        mvc.perform(post(path + "/soil-tests").with(jwt().jwt(j -> j.subject(supervisor.toString())))
                .contentType(MediaType.APPLICATION_JSON).content(body.formatted(zone2.getId()))).andExpect(status().isForbidden());
    }

    @Test
    void powerSupplies_checkTheRoleAndTheFarm() throws Exception {
        String own = "/api/v1/farms/" + farm.getId() + "/power-supplies";
        String supply = """
                {"code":"GEN","name":"Generator","effectiveFrom":"2026-03-01","maxPowerW":10000}""";
        String limit = """
                {"effectiveFrom":"2026-03-02","maxPowerW":9000}""";
        for (UUID user : List.of(operator, supervisor, stranger)) {
            mvc.perform(post(own).with(jwt().jwt(j -> j.subject(user.toString())))
                    .contentType(MediaType.APPLICATION_JSON).content(supply)).andExpect(status().isForbidden());
        }
        mvc.perform(get(own).with(jwt().jwt(j -> j.subject(stranger.toString())))).andExpect(status().isForbidden());
        mvc.perform(get(own).with(jwt().jwt(j -> j.subject(operator.toString())))).andExpect(status().isOk());
        for (String path : List.of("/limits", "/loads")) {
            mvc.perform(post(own + "/" + UUID.randomUUID() + path).with(jwt().jwt(j -> j.subject(supervisor.toString())))
                    .contentType(MediaType.APPLICATION_JSON).content(path.equals("/limits") ? limit : """
                            {"pumpId":"%s","effectiveFrom":"2026-03-02","ratedPowerW":100}""".formatted(UUID.randomUUID())))
                    .andExpect(status().isForbidden());
        }
    }

    // ------------------------------------------------------------------ alert and snapshot paging

    @Test
    void alertsPageWithoutGapsOrRepeats() throws Exception {
        LocalDate d = LocalDate.of(2026, 3, 10);
        for (int i = 0; i < 5; i++) {
            alertService.raiseSystemAlert(farm.getId(), zone.getId(), zone.getId() + ":PG_" + i,
                    "PG_" + i, "WARNING", "m" + i, Map.of(), d);
        }
        String url = farmUrl(farm, "/alerts?limit=2&offset=");
        String r0 = mvc.perform(get(url + "0").with(as(operator))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String r2 = mvc.perform(get(url + "2").with(as(operator))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String r4 = mvc.perform(get(url + "4").with(as(operator))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        List<String> ids0 = com.jayway.jsonpath.JsonPath.read(r0, "$[*].id");
        List<String> ids2 = com.jayway.jsonpath.JsonPath.read(r2, "$[*].id");
        List<String> ids4 = com.jayway.jsonpath.JsonPath.read(r4, "$[*].id");
        assertEquals(2, ids0.size());
        assertEquals(2, ids2.size());
        assertEquals(1, ids4.size());
        java.util.Set<String> distinct = new java.util.HashSet<>(ids0);
        distinct.addAll(ids2);
        distinct.addAll(ids4);
        assertEquals(5, distinct.size());
    }

    @Test
    void alertsFilterByStatusSeverityAndDate() throws Exception {
        LocalDate first = LocalDate.of(2026, 3, 5);
        LocalDate last = LocalDate.of(2026, 3, 8);
        UUID critId = alertService.raiseSystemAlert(farm.getId(), zone.getId(), zone.getId() + ":CRIT",
                "CRIT_CODE", "CRITICAL", "crit", Map.of(), first);
        alertService.raiseSystemAlert(farm.getId(), zone.getId(), zone.getId() + ":CRIT",
                "CRIT_CODE", "CRITICAL", "crit2", Map.of(), last);
        UUID resId = alertService.raiseSystemAlert(farm.getId(), zone.getId(), zone.getId() + ":RES",
                "RES_CODE", "WARNING", "warn", Map.of(), first);
        alertService.transition(resId, "RESOLVED", supervisor, "fixed");

        mvc.perform(get(farmUrl(farm, "/alerts?severity=CRITICAL")).with(as(operator)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(critId.toString()));
        mvc.perform(get(farmUrl(farm, "/alerts?status=RESOLVED")).with(as(operator)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(resId.toString()));
        mvc.perform(get(farmUrl(farm, "/alerts?from=2026-03-08&to=2026-03-08")).with(as(operator)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(critId.toString()));
        mvc.perform(get(farmUrl(farm, "/alerts?from=2026-03-09")).with(as(operator)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void alertsCarryTheirLastRunId_orNull() throws Exception {
        UUID id = alertService.raiseSystemAlert(farm.getId(), zone.getId(), zone.getId() + ":TRACE",
                "TRACE_CODE", "WARNING", "trace", Map.of(), LocalDate.of(2026, 3, 5));
        mvc.perform(get(farmUrl(farm, "/alerts")).with(as(operator)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].lastRunId").value(nullValue()));

        UUID runId = jdbc.queryForObject("insert into calculation_runs (farm_id, zone_id, calc_date, module, "
                + "calc_config_version_id, idempotency_key, status) select ?, ?, date '2026-03-05', 'water_balance', "
                + "id, 'trace-run', 'incomplete' from calc_config_versions limit 1 returning id",
                UUID.class, farm.getId(), zone.getId());
        jdbc.update("update anomaly_alerts set last_run_id = ? where id = ?", runId, id);
        mvc.perform(get(farmUrl(farm, "/alerts")).with(as(operator)))
                .andExpect(jsonPath("$[0].lastRunId").value(runId.toString()));
    }

    @Test
    void alertsRefuseUnknownStatus() throws Exception {
        mvc.perform(get(farmUrl(farm, "/alerts?status=DONE")).with(as(operator)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void alertsStayInsideTheFarm() throws Exception {
        alertService.raiseSystemAlert(farm2.getId(), zone2.getId(), zone2.getId() + ":OTHER",
                "OTHER_CODE", "CRITICAL", "other", Map.of(), LocalDate.of(2026, 3, 10));
        mvc.perform(get(farmUrl(farm, "/alerts?includeResolved=true&severity=CRITICAL")).with(as(operator)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get(farmUrl(farm2, "/alerts?severity=CRITICAL")).with(as(operator)))
                .andExpect(status().isForbidden());
    }

    @Test
    void snapshotsPageWithOffset() throws Exception {
        reading(D1, 5.0, 4);
        run(D1, "s1");
        reading(D2, 3.0, 4);
        run(D2, "s2");
        reading(D3, 1.0, 4);
        run(D3, "s3");

        mvc.perform(get(farmUrl(farm, "/zones/" + zone.getId() + "/snapshots?limit=2&offset=2")).with(as(operator)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].snapshotDate").value(D1.toString()));
    }

    @Test
    void http_unconfirmedModules() throws Exception {
        mvc.perform(get(farmUrl(farm, "/unconfirmed-modules")).with(as(operator)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray());
        mvc.perform(get(farmUrl(farm, "/unconfirmed-modules")).with(as(stranger)))
                .andExpect(status().isForbidden());
    }

    @Test
    void cutover_pinnedCompanyStaysOnV1AcrossNewYear() throws Exception {
        jdbc.execute("select pin_water_balance_v1('" + org.getId() + "')");
        LocalDate dec31 = LocalDate.of(2026, 12, 31);
        LocalDate jan1 = LocalDate.of(2027, 1, 1);
        inputs.saveBaseline(zone, new StorageBaselineRequest(zone.getId(), dec31,
                new BigDecimal("130"), "manual", "measured"), supervisor);
        reading(dec31, 0.0, 4.0);
        reading(jan1, 0.0, 4.0);

        String bodyDec31 = "{\"zoneId\":\"" + zone.getId() + "\",\"date\":\"" + dec31 + "\"}";
        String bodyJan1 = "{\"zoneId\":\"" + zone.getId() + "\",\"date\":\"" + jan1 + "\"}";
        String res1 = mvc.perform(post(farmUrl(farm, "/runs")).with(as(supervisor))
                        .header("Idempotency-Key", "cutover-dec31")
                        .contentType(MediaType.APPLICATION_JSON).content(bodyDec31))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.snapshot.moduleVersion").value(1))
                .andReturn().getResponse().getContentAsString();
        String res2 = mvc.perform(post(farmUrl(farm, "/runs")).with(as(supervisor))
                        .header("Idempotency-Key", "cutover-jan1")
                        .contentType(MediaType.APPLICATION_JSON).content(bodyJan1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.snapshot.moduleVersion").value(1))
                .andReturn().getResponse().getContentAsString();

        BigDecimal close1 = new BigDecimal(com.jayway.jsonpath.JsonPath.read(res1, "$.snapshot.closingMm").toString());
        BigDecimal open2 = new BigDecimal(com.jayway.jsonpath.JsonPath.read(res2, "$.snapshot.openingMm").toString());
        assertEquals(0, close1.compareTo(open2), "2027-01-01 must open with 2026-12-31 closing value");
    }
}
