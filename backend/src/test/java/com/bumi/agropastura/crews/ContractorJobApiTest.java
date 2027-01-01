package com.bumi.agropastura.crews;

import com.bumi.agropastura.service.IdempotencyService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456")
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class ContractorJobApiTest {

    // Minimal valid 1x1 JPEG bytes accepted by PhotoCheck.
    private static final byte[] MIN_JPEG = new byte[]{
            (byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0x00, 0x10,
            'J', 'F', 'I', 'F', 0x00, 0x01, 0x01, 0x00, 0x00, 0x01, 0x00, 0x01, 0x00, 0x00,
            (byte) 0xFF, (byte) 0xDB, 0x00, 0x43, 0x00,
            0x01, 0x01, 0x01, 0x01, 0x01, 0x01, 0x01, 0x01, 0x01, 0x01, 0x01, 0x01, 0x01, 0x01, 0x01, 0x01,
            0x01, 0x01, 0x01, 0x01, 0x01, 0x01, 0x01, 0x01, 0x01, 0x01, 0x01, 0x01, 0x01, 0x01, 0x01, 0x01,
            0x01, 0x01, 0x01, 0x01, 0x01, 0x01, 0x01, 0x01, 0x01, 0x01, 0x01, 0x01, 0x01, 0x01, 0x01, 0x01,
            0x01, 0x01, 0x01, 0x01, 0x01, 0x01, 0x01, 0x01, 0x01, 0x01, 0x01, 0x01, 0x01, 0x01, 0x01, 0x01,
            (byte) 0xFF, (byte) 0xC0, 0x00, 0x0B, 0x08, 0x00, 0x01, 0x00, 0x01, 0x01, 0x01, 0x11, 0x00,
            (byte) 0xFF, (byte) 0xDA, 0x00, 0x08, 0x01, 0x01, 0x00, 0x00, 0x3F, 0x00, 0x7F,
            (byte) 0xFF, (byte) 0xD9
    };

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;

    UUID owner, manager, supervisor, otherSupervisor, operator, stranger, orgId, otherOrgId, farmId, otherFarmId, contractorId;

    @BeforeEach
    void fixtures() {
        owner = UUID.randomUUID();
        manager = UUID.randomUUID();
        supervisor = UUID.randomUUID();
        otherSupervisor = UUID.randomUUID();
        operator = UUID.randomUUID();
        stranger = UUID.randomUUID();
        for (UUID u : List.of(owner, manager, supervisor, otherSupervisor, operator, stranger)) {
            jdbc.update("insert into auth.users(id) values (?)", u);
        }
        orgId = jdbc.queryForObject("insert into organizations (name) values ('PT Borongan') returning id", UUID.class);
        otherOrgId = jdbc.queryForObject("insert into organizations (name) values ('PT OtherBorongan') returning id", UUID.class);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'owner')", orgId, owner);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'supervisor')", orgId, manager);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'supervisor')", orgId, supervisor);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'supervisor')", orgId, otherSupervisor);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'field_operator')", orgId, operator);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'owner')", otherOrgId, stranger);

        farmId = jdbc.queryForObject(
                "insert into farms (organization_id, code, name, timezone) values (?, 'BR-1', 'Borongan Farm', 'Asia/Jakarta') returning id",
                UUID.class, orgId);
        otherFarmId = jdbc.queryForObject(
                "insert into farms (organization_id, code, name, timezone) values (?, 'BR-2', 'Other Farm', 'Asia/Jakarta') returning id",
                UUID.class, otherOrgId);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'manager', array['field_ops'])", farmId, manager);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'supervisor', array['field_ops'])", farmId, supervisor);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'supervisor', array['field_ops'])", farmId, otherSupervisor);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'field_operator', array['field_ops'])", farmId, operator);

        contractorId = jdbc.queryForObject("""
                insert into crew_workers (farm_id, code, name, worker_kind, contractor_company, pay_basis, created_by)
                values (?, 'W-C1', 'Dedi Kurniawan', 'contractor', 'CV Tani Mandiri', 'piece', ?)
                returning id
                """, UUID.class, farmId, manager);
    }

    @Test
    void fullWorkflow_progressPhoto_reject_rework_signOff_andLinkedExpense() throws Exception {
        // 1. Manager creates contractor job with agreed amount
        String jobRes = mvc.perform(post("/api/v1/farms/" + farmId + "/crews/contractor-jobs")
                        .with(jwt().jwt(j -> j.subject(manager.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"jobCode":"BOR-01","contractorWorkerId":"%s","workType":"clearing",
                                 "title":"Clear Block A","targetType":"farm","agreedAmountIdr":3500000,
                                 "startDate":"2026-12-01"}
                                """.formatted(contractorId)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String jobId = json.readTree(jobRes).get("id").asText();

        // Cross-farm isolation
        mvc.perform(get("/api/v1/farms/" + farmId + "/crews/contractor-jobs/" + jobId)
                        .with(jwt().jwt(j -> j.subject(stranger.toString()))))
                .andExpect(status().isForbidden());

        // 2. Field operator logs progress + uploads photo
        UUID progressId1 = UUID.randomUUID();
        mvc.perform(post("/api/v1/farms/" + farmId + "/crews/contractor-jobs/" + jobId + "/progress")
                        .with(jwt().jwt(j -> j.subject(operator.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"id":"%s","progressDate":"2026-12-02","progressPct":70,
                                 "note":"West section cleared"}
                                """.formatted(progressId1)))
                .andExpect(status().isCreated());

        String sha = IdempotencyService.sha256Hex(MIN_JPEG);
        String initRes = mvc.perform(post("/api/v1/farms/" + farmId + "/attachments/init")
                        .with(jwt().jwt(j -> j.subject(operator.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"clientId":"%s","subjectType":"contractor_progress","subjectId":"%s",
                                 "fileName":"proof.jpg","contentType":"image/jpeg","byteSize":%d,"sha256":"%s"}
                                """.formatted(UUID.randomUUID(), progressId1, MIN_JPEG.length, sha)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String attachId = json.readTree(initRes).get("id").asText();

        mvc.perform(put("/api/v1/farms/" + farmId + "/attachments/" + attachId + "/chunks")
                        .with(jwt().jwt(j -> j.subject(operator.toString())))
                        .param("offset", "0")
                        .contentType(MediaType.APPLICATION_OCTET_STREAM)
                        .content(MIN_JPEG))
                .andExpect(status().isOk());

        mvc.perform(post("/api/v1/farms/" + farmId + "/attachments/" + attachId + "/complete")
                        .with(jwt().jwt(j -> j.subject(operator.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("complete"));

        // 3. Expense before sign-off is blocked (409)
        mvc.perform(post("/api/v1/farms/" + farmId + "/finance/expenses")
                        .with(jwt().jwt(j -> j.subject(manager.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"expenseDate":"2026-12-03","category":"labour","targetType":"farm",
                                 "description":"Clearing BOR-01","amountIdr":3500000,"contractorJobId":"%s"}
                                """.formatted(jobId)))
                .andExpect(status().isConflict());

        // 4. Supervisor rejects with rework note -> job stays in_progress
        mvc.perform(post("/api/v1/farms/" + farmId + "/crews/contractor-jobs/" + jobId + "/sign-off")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"rejected\",\"note\":\"North corner needs rework\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.decision").value("rejected"))
                .andExpect(jsonPath("$.selfSigned").value(false));

        // 5. Operator logs follow-up progress at 100%
        mvc.perform(post("/api/v1/farms/" + farmId + "/crews/contractor-jobs/" + jobId + "/progress")
                        .with(jwt().jwt(j -> j.subject(operator.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"progressDate\":\"2026-12-04\",\"progressPct\":100,\"note\":\"North corner cleared\"}"))
                .andExpect(status().isCreated());

        // 6. Another supervisor approves sign-off (photo already exists on progressId1)
        mvc.perform(post("/api/v1/farms/" + farmId + "/crews/contractor-jobs/" + jobId + "/sign-off")
                        .with(jwt().jwt(j -> j.subject(otherSupervisor.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"approved\",\"note\":\"All areas cleared\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.decision").value("approved"))
                .andExpect(jsonPath("$.photoCount").value(1));

        // 7. Manager records linked expense -> 201
        mvc.perform(post("/api/v1/farms/" + farmId + "/finance/expenses")
                        .with(jwt().jwt(j -> j.subject(manager.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"expenseDate":"2026-12-05","category":"labour","targetType":"farm",
                                 "description":"Clearing BOR-01","vendorName":"CV Tani Mandiri",
                                 "amountIdr":3500000,"receiptRef":"KW-01","contractorJobId":"%s"}
                                """.formatted(jobId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.contractorJobCode").value("BOR-01"));

        // 8. Second active expense for the same job -> 409
        mvc.perform(post("/api/v1/farms/" + farmId + "/finance/expenses")
                        .with(jwt().jwt(j -> j.subject(manager.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"expenseDate":"2026-12-06","category":"labour","targetType":"farm",
                                 "description":"Duplicate BOR-01","amountIdr":3500000,"contractorJobId":"%s"}
                                """.formatted(jobId)))
                .andExpect(status().isConflict());

        // 9. Append-only DB triggers block update/delete
        assertAppendOnly("update contractor_job_progress set note = 'tampered' where id = ?", progressId1);
        assertAppendOnly("delete from contractor_job_signoffs where job_id = ?", UUID.fromString(jobId));

        // 10. Supervisor cannot see money fields
        mvc.perform(get("/api/v1/farms/" + farmId + "/crews/contractor-jobs")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].agreedAmountIdr").doesNotExist())
                .andExpect(jsonPath("$[0].expenseId").doesNotExist());
    }

    /** Postgres aborts the transaction on a refused statement, so undo to a savepoint before going on. */
    private void assertAppendOnly(String sql, Object id) {
        jdbc.execute("savepoint refused");
        DataAccessException refused = assertThrows(DataAccessException.class, () -> jdbc.update(sql, id));
        jdbc.execute("rollback to savepoint refused");
        assertTrue(refused.getMostSpecificCause().getMessage().contains("append-only"), refused.getMessage());
    }
}
