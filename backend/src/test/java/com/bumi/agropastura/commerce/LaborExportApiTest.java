package com.bumi.agropastura.commerce;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.reset;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@Transactional
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
class LaborExportApiTest {

    private static final LocalDate DAY = LocalDate.of(2026, 5, 4);

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @SpyBean LaborExportService labor;

    UUID manager, supervisor, commerceOnly, orgId, farmId;

    @BeforeEach
    void setUp() {
        manager = user("owner");
        orgId = jdbc.queryForObject("insert into organizations (name) values ('PT Labor') returning id", UUID.class);
        farmId = jdbc.queryForObject("insert into farms (organization_id, code, name, timezone) values (?, ?, 'Farm', 'UTC') returning id",
                UUID.class, orgId, "LB-" + UUID.randomUUID().toString().substring(0, 6));
        supervisor = user("supervisor");
        commerceOnly = user("manager");
        member(manager, "owner", "manager", "all");
        member(supervisor, "supervisor", "supervisor", "all");
        member(commerceOnly, "field_operator", "manager", "commerce");
        jdbc.update("update org_module_configs set enabled = true where organization_id = ? and module_key in ('commerce_b2b', 'field_ops')", orgId);
    }

    private UUID user(String ignored) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into auth.users(id) values (?)", id);
        return id;
    }

    private void member(UUID user, String orgRole, String farmRole, String scope) {
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, ?)", orgId, user, orgRole);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, ?, array[?])", farmId, user, farmRole, scope);
    }

    private UUID worker(String code, String payBasis, Integer dailyRate) {
        return jdbc.queryForObject("insert into crew_workers (farm_id, code, name, worker_kind, pay_basis, daily_rate_idr)"
                + " values (?, ?, ?, 'employee', ?, ?) returning id", UUID.class, farmId, code, "Worker " + code, payBasis, dailyRate);
    }

    private UUID attendance(UUID worker, LocalDate day) {
        return jdbc.queryForObject("insert into crew_attendance (id, farm_id, worker_id, work_date, status, recorded_by)"
                + " values (gen_random_uuid(), ?, ?, ?, 'present', ?) returning id", UUID.class, farmId, worker, java.sql.Date.valueOf(day), manager);
    }

    private void piece(UUID worker, String task, int quantity) {
        jdbc.update("insert into crew_piece_entries (id, farm_id, worker_id, work_date, task_code, quantity, uom_code, recorded_by)"
                + " values (gen_random_uuid(), ?, ?, ?, ?, ?, 'kg', ?)", farmId, worker, java.sql.Date.valueOf(DAY), task, quantity, manager);
    }

    private String body(String code, boolean approved, LocalDate from, LocalDate to) {
        return """
                {"batchCode":"%s","includeInvoices":false,"laborFrom":"%s","laborTo":"%s","laborApproved":%s}
                """.formatted(code, from, to, approved);
    }

    private ResultActions export(UUID user, String key, String body) throws Exception {
        return mvc.perform(post("/api/v1/farms/" + farmId + "/commerce/export-batches")
                .with(jwt().jwt(j -> j.subject(user.toString()))).header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions export(String code) throws Exception {
        return export(manager, code, body(code, true, DAY, DAY));
    }

    private JsonNode created(ResultActions result) throws Exception {
        result.andExpect(status().isCreated());
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private void invoice() {
        UUID buyer = UUID.randomUUID();
        jdbc.update("insert into com_counterparties (id, organization_id, farm_id, code, name, party_kind)"
                + " values (?, ?, ?, 'B1', 'Buyer', 'customer')", buyer, orgId, farmId);
        jdbc.update("insert into com_invoices (id, organization_id, farm_id, invoice_no, direction, counterparty_id,"
                        + " issued_on, subtotal_idr, tax_idr, total_idr, currency, status)"
                        + " values (?, ?, ?, 'INV-1', 'sale', ?, ?, 1000, 0, 1000, 'IDR', 'issued')",
                UUID.randomUUID(), orgId, farmId, buyer, java.sql.Date.valueOf(DAY));
    }

    private int count(String table) {
        return jdbc.queryForObject("select count(*) from " + table + " where farm_id = ?", Integer.class, farmId);
    }

    /** A new revision of an attendance row, voiding it. */
    private void voidAttendance(UUID id) {
        jdbc.update("insert into crew_attendance (id, farm_id, worker_id, work_date, status, recorded_by, corrects_id, voided)"
                + " select gen_random_uuid(), farm_id, worker_id, work_date, status, recorded_by, id, true"
                + " from crew_attendance where id = ?", id);
    }

    @Test
    void voidedAndEnteredAgainAfterExport_isNotPaidTwice() throws Exception {
        UUID worker = worker("W1", "daily", 100000);
        UUID first = attendance(worker, DAY);
        created(export("B1"));
        voidAttendance(first);
        attendance(worker, DAY);

        JsonNode again = created(export("B2"));
        assertThat(again.get("laborPricedIdr").isNull()).isTrue();
        assertThat(again.get("laborItems")).hasSize(1);
        assertThat(again.get("laborItems").get(0).get("missingReasons").toString()).contains("CORRECTED_AFTER_EXPORT");
    }

    @Test
    void labor_takesTheCrewLockBeforeReading() throws Exception {
        attendance(worker("W1", "daily", 100000), DAY);
        String held = "select count(*) from pg_locks where locktype = 'advisory' and pid = pg_backend_pid() and objsubid = 1"
                + " and ((classid::bigint << 32) | objid::bigint) = hashtextextended(?, 0)";
        assertThat(jdbc.queryForObject(held, Integer.class, "crews:" + farmId)).isZero();
        created(export("B1"));
        assertThat(jdbc.queryForObject(held, Integer.class, "crews:" + farmId)).isPositive();
    }

    @Test
    void batchList_hidesCrewPayFromAManagerWithoutFieldOps() throws Exception {
        attendance(worker("W1", "daily", 100000), DAY);
        created(export("B1"));

        mvc.perform(get("/api/v1/farms/" + farmId + "/commerce/export-batches")
                        .with(jwt().jwt(j -> j.subject(commerceOnly.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].batchCode").value("B1"))
                .andExpect(jsonPath("$[0].laborItems.length()").value(0))
                .andExpect(jsonPath("$[0].laborPricedIdr").doesNotExist())
                .andExpect(jsonPath("$[0].laborTotalIdr").doesNotExist());
    }

    @Test
    void laborWithoutApproval_returns400() throws Exception {
        attendance(worker("W1", "daily", 100000), DAY);
        export(manager, "k", body("B", false, DAY, DAY)).andExpect(status().isBadRequest());
        export(manager, "k2", body("B", true, DAY, DAY.minusDays(1))).andExpect(status().isBadRequest());
        export(manager, "k3", body("B", true, DAY, LocalDate.now().plusDays(2))).andExpect(status().isBadRequest());
        export(manager, "k4", body("B", true, DAY.minusDays(366), DAY)).andExpect(status().isBadRequest());
    }

    @Test
    void supervisor_andManagerWithoutFieldOps_return403() throws Exception {
        export(supervisor, "k1", body("B", true, DAY, DAY)).andExpect(status().isForbidden());
        export(commerceOnly, "k2", body("B", true, DAY, DAY)).andExpect(status().isForbidden());
    }

    @Test
    void laborOnlyBatch_storesApproval_andHasNullInvoiceTotal() throws Exception {
        attendance(worker("W1", "daily", 100000), DAY);
        JsonNode batch = created(export("B1"));
        assertThat(batch.get("approvedBy").asText()).isEqualTo(manager.toString());
        assertThat(batch.get("approvedAt").isNull()).isFalse();
        assertThat(batch.get("totalAmountIdr").isNull()).isTrue();
        assertThat(batch.get("laborTotalIdr").asDouble()).isEqualTo(100000d);
        assertThat(batch.get("laborWorkerCount").asInt()).isEqualTo(1);
        assertThat(batch.get("laborItems").get(0).get("workerCode").asText()).isEqualTo("W1");
    }

    @Test
    void invoiceOnlyRequest_isUnchanged() throws Exception {
        invoice();
        JsonNode batch = created(export(manager, "k", "{\"batchCode\":\"I1\"}"));
        assertThat(batch.get("totalAmountIdr").asDouble()).isEqualTo(1000d);
        assertThat(batch.get("approvedBy").isNull()).isTrue();
        assertThat(batch.get("laborTotalIdr").isNull()).isTrue();
        assertThat(batch.get("laborItems")).isEmpty();
    }

    @Test
    void anyUnpricedLine_makesLaborTotalNull_butKeepsPricedSum() throws Exception {
        attendance(worker("W1", "daily", 100000), DAY);
        attendance(worker("W2", "daily", null), DAY);
        JsonNode batch = created(export("B1"));
        assertThat(batch.get("laborTotalIdr").isNull()).isTrue();
        assertThat(batch.get("laborPricedIdr").asDouble()).isEqualTo(100000d);
        assertThat(batch.get("laborUnpricedCount").asInt()).isEqualTo(1);
    }

    @Test
    void overlappingPeriod_exportsOnlyNewSources() throws Exception {
        UUID w = worker("W1", "daily", 100000);
        attendance(w, DAY);
        created(export("B1"));
        attendance(w, DAY.plusDays(1));
        JsonNode second = created(export(manager, "k2", body("B2", true, DAY, DAY.plusDays(1))));
        assertThat(second.get("laborPricedIdr").asDouble()).isEqualTo(100000d);
        assertThat(count("com_export_batch_labor_sources")).isEqualTo(2);
    }

    @Test
    void unpricedEntry_isExportedAfterRateIsSet() throws Exception {
        UUID w = worker("W1", "piece", null);
        piece(w, "harvest", 10);
        invoice();
        JsonNode first = created(export(manager, "k1",
                "{\"batchCode\":\"B1\",\"laborFrom\":\"%s\",\"laborTo\":\"%s\",\"laborApproved\":true}".formatted(DAY, DAY)));
        assertThat(first.get("laborPricedIdr").isNull()).isTrue();
        assertThat(count("com_export_batch_labor_sources")).isZero();
        jdbc.update("insert into crew_piece_rates (farm_id, task_code, uom_code, rate_per_unit, effective_from, created_by)"
                + " values (?, 'harvest', 'kg', 500, ?, ?)", farmId, java.sql.Date.valueOf(DAY), manager);
        assertThat(created(export("B2")).get("laborPricedIdr").asDouble()).isEqualTo(5000d);
    }

    @Test
    void nothingPricedAndNoInvoices_returns409() throws Exception {
        attendance(worker("W1", "daily", null), DAY);
        export("B1").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NOTHING_TO_EXPORT"));
        assertThat(count("com_export_batches")).isZero();
    }

    @Test
    void moreThan500Entries_areAllExported() throws Exception {
        UUID w = worker("W1", "piece", null);
        jdbc.update("insert into crew_piece_entries (id, farm_id, worker_id, work_date, task_code, quantity, uom_code, recorded_by)"
                        + " select gen_random_uuid(), ?, ?, ?, 'harvest', 1, 'kg', ? from generate_series(1, 501)",
                farmId, w, java.sql.Date.valueOf(DAY), manager);
        jdbc.update("insert into crew_piece_rates (farm_id, task_code, uom_code, rate_per_unit, effective_from, created_by)"
                + " values (?, 'harvest', 'kg', 1, ?, ?)", farmId, java.sql.Date.valueOf(DAY), manager);
        JsonNode batch = created(export("B1"));
        assertThat(batch.get("laborPricedIdr").asDouble()).isEqualTo(501d);
        assertThat(batch.get("laborItems").get(0).get("entryCount").asInt()).isEqualTo(501);
    }

    @Test
    void sameIdempotencyKey_returnsSameBatch() throws Exception {
        attendance(worker("W1", "daily", 100000), DAY);
        assertThat(created(export("B1")).get("id")).isEqualTo(created(export("B1")).get("id"));
        assertThat(count("com_export_batches")).isEqualTo(1);
    }

    /** Runs without a test transaction: only then can the rollback be observed. */
    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void lockConflict_returns409_andRollsBackInvoices() throws Exception {
        UUID w = worker("W1", "daily", 100000);
        attendance(w, DAY);
        JsonNode first = created(export("B1"));
        UUID later = attendance(w, DAY.plusDays(1));
        invoice();
        UUID batchId = UUID.fromString(first.get("id").asText());
        UUID itemId = UUID.fromString(first.get("laborItems").get(0).get("id").asText());
        // Another export takes the entry between this request's read and its write.
        doAnswer(call -> {
            Object plan = call.callRealMethod();
            jdbc.update("insert into com_export_batch_labor_sources (organization_id, farm_id, batch_id, item_id,"
                    + " source_type, source_id, amount_idr) values (?, ?, ?, ?, 'crew_attendance', ?, 1)",
                    orgId, farmId, batchId, itemId, later);
            return plan;
        }).when(labor).plan(any(), any(), any());

        export(manager, "k2", "{\"batchCode\":\"B2\",\"laborFrom\":\"%s\",\"laborTo\":\"%s\",\"laborApproved\":true}"
                .formatted(DAY, DAY.plusDays(1)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("LABOR_ALREADY_EXPORTED"));
        reset(labor);

        assertThat(count("com_export_batches")).isEqualTo(1);
        assertThat(jdbc.queryForObject("select status from com_invoices where farm_id = ?", String.class, farmId))
                .isEqualTo("issued");
    }
}
