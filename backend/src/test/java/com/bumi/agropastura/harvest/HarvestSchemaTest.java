package com.bumi.agropastura.harvest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

/** Migration 052: harvest reconciliation tables, current-record views and supervisor-only access. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class HarvestSchemaTest {

    static final UUID FARM = UUID.fromString("c0000000-0000-0000-0000-000000000001");
    static final UUID ZONE = UUID.fromString("e0000000-0000-0000-0000-000000000002");
    static final UUID SUPERVISOR = UUID.fromString("b0000000-0000-0000-0000-000000000003");
    static final UUID OPERATOR = UUID.fromString("b0000000-0000-0000-0000-000000000004");

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired JdbcTemplate jdbc;

    @Test
    void recordsAreAppendOnly() {
        UUID mill = mill();
        UUID load = load(null, null, false);
        line(load);
        ticket(load, mill, 9000, 5000, null, null, false);
        bunchWeight();
        writeOff();
        settings();
        for (String table : List.of("truck_loads", "truck_load_lines", "mill_tickets", "bunch_weights",
                "harvest_write_offs", "harvest_settings")) {
            refused("update " + table + " set farm_id = farm_id");
            refused("delete from " + table);
        }
    }

    @Test
    void currentViews_hideCorrectedAndVoided() {
        UUID mill = mill();
        UUID load = load(null, null, false);
        UUID ticket = ticket(load, mill, 9000, 5000, null, null, false);
        UUID report = report(null, false);
        assertEquals(List.of(load), current("current_truck_loads"));
        assertEquals(List.of(ticket), current("current_mill_tickets"));
        assertEquals(List.of(report), current("current_harvest_reports"));

        UUID load2 = load(load, load, false);
        UUID ticket2 = ticket(load, mill, 9100, 5000, ticket, ticket, false);
        UUID report2 = report(report, false);
        assertEquals(List.of(load2), current("current_truck_loads"));
        assertEquals(List.of(ticket2), current("current_mill_tickets"));
        assertEquals(List.of(report2), current("current_harvest_reports"));

        load(load, load2, true);
        ticket(load, mill, 9100, 5000, ticket, ticket2, true);
        report(report2, true);
        assertEquals(List.of(), current("current_truck_loads"));
        assertEquals(List.of(), current("current_mill_tickets"));
        assertEquals(List.of(), current("current_harvest_reports"));
    }

    @Test
    void netMustBePositive() {
        UUID mill = mill();
        UUID load = load(null, null, false);
        assertThrows(DataIntegrityViolationException.class,
                () -> ticket(load, mill, 5000, 5000, null, null, false));
    }

    @Test
    void keepsOlderSubjectTypes() {
        String attachmentsDef = constraintDef("attachments", "attachments_subject_type_check");
        for (String t : List.of("work_order", "field_report", "fire_stop", "mill_ticket")) {
            assertTrue(attachmentsDef.contains("'" + t + "'"), attachmentsDef);
        }
        List<String> subjects = List.of("zone", "batch", "herd", "lot", "cold_room", "device",
                "irrigation_line", "pump", "farm", "herd_pen", "truck_load");
        for (String[] pair : List.of(
                new String[]{"calculation_runs", "calculation_runs_subject_type_check"},
                new String[]{"calculation_results", "ck_results_subject_type"},
                new String[]{"calc_jobs", "ck_calc_jobs_subject_type"})) {
            String def = constraintDef(pair[0], pair[1]);
            for (String s : subjects) assertTrue(def.contains("'" + s + "'"), pair[0] + ": " + def);
        }
        String refsDef = constraintDef("run_input_refs", "run_input_refs_ref_type_check");
        for (String r : List.of("truck_load", "mill_ticket", "bunch_weight", "prior_result")) {
            assertTrue(refsDef.contains("'" + r + "'"), refsDef);
        }
    }

    @Test
    void cutCannotExceedNet() {
        UUID mill = mill();
        UUID load = load(null, null, false);
        jdbc.execute("savepoint bad_cut");
        assertThrows(DataIntegrityViolationException.class,
                () -> ticketWithDeduction(load, mill, 10000, 5000, 5001));
        jdbc.execute("rollback to savepoint bad_cut");
        ticketWithDeduction(load, mill, 10000, 5000, 5000);
    }

    @Test
    void thresholdsAreSeeded() {
        assertEquals(1, jdbc.queryForObject("select count(*) from calc_config_versions where module = 'harvest.trip'"
                + " and version = 1 and module_version = 1 and effective_from = '1970-01-01' and notes like 'PLACEHOLDER:%'"
                + " and config = '{\"gap_pct_limit\":3,\"critical_pct\":10,\"ticket_hours\":24,"
                + "\"independence_days\":2}'::jsonb", Integer.class));
        assertEquals(1, jdbc.queryForObject("select count(*) from calc_config_versions where module = 'harvest.block'"
                + " and version = 1 and module_version = 1 and effective_from = '1970-01-01' and notes like 'PLACEHOLDER:%'"
                + " and config = '{\"uncollected_days\":2}'::jsonb", Integer.class));
    }

    @Test
    void operatorCannotReadHarvestResults() {
        String mine = "'" + calculation("harvest.trip", "truck_load", UUID.randomUUID(), null, "HARVEST_WEIGHT_GAP",
                "truck_load") + "', '" + calculation("water_balance", "zone", ZONE, ZONE, "WATER_STRESS",
                "field_reading") + "'";
        // Supabase grants these by default; the scratch database does not. Rolled back with the test.
        jdbc.execute("grant select on calculation_runs, calculation_results, run_input_refs, calc_jobs,"
                + " anomaly_alerts, alert_transitions to authenticated");

        String runs = "select module from calculation_runs where farm_id = '" + FARM
                + "' and module in ('harvest.trip', 'water_balance')";
        List<String> queries = List.of(
                runs,
                "select module_key from calculation_results",
                "select r.module from run_input_refs x join (select id, module from calculation_runs) r on r.id = x.run_id",
                "select module_key from calc_jobs",
                "select case when code like 'HARVEST%' then 'harvest.trip' else 'water_balance' end from anomaly_alerts",
                "select reason from alert_transitions");

        actAs(OPERATOR);
        for (String q : queries) assertEquals(List.of("water_balance"), distinct(q), q);
        // without the join, which would hide a leaked ref behind the run policy; only this test's own refs
        String refs = "run_input_refs where ref_id in (" + mine + ")";
        assertEquals(1, count(refs));
        actAs(SUPERVISOR);
        for (String q : queries) assertEquals(List.of("harvest.trip", "water_balance"), distinct(q), q);
        assertEquals(2, count(refs));
    }

    @Test
    void operatorCannotReadTicketTables() {
        UUID mill = mill();
        UUID load = load(null, null, false);
        line(load);
        UUID ticket = ticket(load, mill, 9000, 5000, null, null, false);
        bunchWeight();
        writeOff();
        settings();
        attachment("mill_ticket", ticket);
        attachment("field_report", UUID.randomUUID());

        List<String> hidden = List.of("mill_tickets", "current_mill_tickets", "bunch_weights",
                "harvest_write_offs", "harvest_settings", "attachments where subject_type = 'mill_ticket'");
        List<String> shared = List.of("mills", "truck_loads", "current_truck_loads", "truck_load_lines",
                "attachments where subject_type = 'field_report'");

        actAs(OPERATOR);
        for (String from : hidden) assertEquals(0, count(from), from);
        for (String from : shared) assertEquals(1, count(from), from);
        actAs(SUPERVISOR);
        for (String from : hidden) assertEquals(1, count(from), from);
        for (String from : shared) assertEquals(1, count(from), from);
    }

    void actAs(UUID user) {
        jdbc.queryForList("select set_config('request.jwt.claim.sub', ?, true)", user.toString());
        jdbc.execute("set local role authenticated");
    }

    /** A failed statement aborts the transaction, so each attempt gets its own savepoint. */
    void refused(String sql) {
        jdbc.execute("savepoint attempt");
        assertThrows(DataAccessException.class, () -> jdbc.update(sql), sql);
        jdbc.execute("rollback to savepoint attempt");
    }

    int count(String from) {
        return jdbc.queryForObject("select count(*) from " + from, Integer.class);
    }

    List<String> distinct(String sql) {
        return jdbc.queryForList(sql, String.class).stream().distinct().sorted().toList();
    }

    List<UUID> current(String view) {
        return jdbc.queryForList("select id from " + view + " where farm_id = ?", UUID.class, FARM);
    }

    UUID mill() {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into mills (id, farm_id, name, recorded_by) values (?, ?, 'Mill One', ?)",
                id, FARM, SUPERVISOR);
        return id;
    }

    UUID load(UUID rootId, UUID correctsId, boolean voided) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into truck_loads (id, farm_id, root_id, plate, driver_name, loaded_at, corrects_id,"
                        + " voided, recorded_by) values (?, ?, ?, 'BK 1', 'Budi', now(), ?, ?, ?)",
                id, FARM, rootId == null ? id : rootId, correctsId, voided, OPERATOR);
        return id;
    }

    void line(UUID load) {
        jdbc.update("insert into truck_load_lines (load_id, farm_id, zone_id, bunches, recorded_by)"
                + " values (?, ?, ?, 10, ?)", load, FARM, ZONE, OPERATOR);
    }

    String constraintDef(String table, String name) {
        return jdbc.queryForObject(
                "select pg_get_constraintdef(oid) from pg_constraint where conrelid = ?::regclass and conname = ?",
                String.class, table, name);
    }

    UUID ticketWithDeduction(UUID loadRoot, UUID mill, int gross, int tare, int deduction) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into mill_tickets (id, farm_id, root_id, load_root_id, mill_id, ticket_no, gross_kg,"
                        + " tare_kg, deduction_kg, weighed_at, recorded_by)"
                        + " values (?, ?, ?, ?, ?, ?, ?, ?, ?, now(), ?)",
                id, FARM, id, loadRoot, mill, "T-" + id, gross, tare, deduction, OPERATOR);
        return id;
    }

    UUID ticket(UUID loadRoot, UUID mill, int gross, int tare, UUID rootId, UUID correctsId, boolean voided) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into mill_tickets (id, farm_id, root_id, load_root_id, mill_id, ticket_no, gross_kg,"
                        + " tare_kg, weighed_at, corrects_id, voided, recorded_by)"
                        + " values (?, ?, ?, ?, ?, 'T-1', ?, ?, now(), ?, ?, ?)",
                id, FARM, rootId == null ? id : rootId, loadRoot, mill, gross, tare, correctsId, voided, OPERATOR);
        return id;
    }

    UUID report(UUID correctsId, boolean voided) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into harvest_reports (id, farm_id, zone_id, quantity, uom, observed_at, corrects_id,"
                        + " voided, recorded_by) values (?, ?, ?, 10, 'bunch', now(), ?, ?, ?)",
                id, FARM, ZONE, correctsId, voided, OPERATOR);
        return id;
    }

    void bunchWeight() {
        jdbc.update("insert into bunch_weights (id, farm_id, zone_id, avg_kg, sample_bunches, effective_from,"
                        + " recorded_by) values (?, ?, ?, 15, 20, current_date, ?)",
                UUID.randomUUID(), FARM, ZONE, SUPERVISOR);
    }

    void writeOff() {
        jdbc.update("insert into harvest_write_offs (id, farm_id, zone_id, bunches, reason, recorded_by)"
                + " values (?, ?, ?, 3, 'rotten', ?)", UUID.randomUUID(), FARM, ZONE, SUPERVISOR);
    }

    void settings() {
        jdbc.update("insert into harvest_settings (id, farm_id, start_date, recorded_by)"
                + " values (?, ?, current_date, ?)", UUID.randomUUID(), FARM, SUPERVISOR);
    }

    void attachment(String subjectType, UUID subjectId) {
        jdbc.update("insert into attachments (client_id, farm_id, subject_type, subject_id, file_name, content_type,"
                        + " byte_size, sha256, uploaded_by) values (?, ?, ?, ?, 'p.jpg', 'image/jpeg', 1, ?, ?)",
                UUID.randomUUID(), FARM, subjectType, subjectId, "a".repeat(64), OPERATOR);
    }

    /** One run with its result, input ref, job and alert; the transition's reason names the module. Returns the ref id. */
    UUID calculation(String module, String subjectType, UUID subject, UUID zone, String code, String refType) {
        UUID run = jdbc.queryForObject("""
                insert into calculation_runs (farm_id, zone_id, subject_type, subject_id, calc_date, module,
                                              calc_config_version_id, idempotency_key, status)
                select ?, ?, ?, ?, '2026-03-01', ?, id, ?, 'completed' from calc_config_versions
                where module = ? and version = 1 and organization_id is null returning id""", UUID.class,
                FARM, zone, subjectType, subject, module, UUID.randomUUID().toString(), module);
        jdbc.update("""
                insert into calculation_results (run_id, farm_id, module_key, subject_type, subject_id, period_start,
                                                 period_end, acceptance_status)
                values (?, ?, ?, ?, ?, '2026-03-01T00:00:00Z', '2026-03-02T00:00:00Z', 'accepted')""",
                run, FARM, module, subjectType, subject);
        UUID ref = UUID.randomUUID();
        jdbc.update("insert into run_input_refs (run_id, ref_type, ref_id) values (?, ?, ?)", run, refType, ref);
        jdbc.update("""
                insert into calc_jobs (farm_id, module_key, subject_type, subject_id, period_date, origin_date,
                                       reason, run_id)
                values (?, ?, ?, ?, '2026-03-01', '2026-03-01', 'manual', ?)""",
                FARM, module, subjectType, subject, run);
        UUID alert = UUID.randomUUID();
        jdbc.update("""
                insert into anomaly_alerts (id, farm_id, zone_id, dedup_key, code, severity, message, first_seen_date,
                                            last_seen_date, opened_by_run_id, last_run_id)
                values (?, ?, ?, ?, ?, 'WARNING', 'm', '2026-03-01', '2026-03-01', ?, ?)""",
                alert, FARM, zone, subject + ":" + code, code, run, run);
        jdbc.update("insert into alert_transitions (alert_id, to_status, actor_type, run_id, reason)"
                + " values (?, 'OPEN', 'system', ?, ?)", alert, run, module);
        return ref;
    }
}
