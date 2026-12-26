package com.bumi.agropastura;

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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.jobs.enabled=false"})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_SEEDED", matches = "1")
@Transactional
class FloraNpkApiTest {

    static final String FARM_ID = "c0000000-0000-0000-0000-000000000001";
    static final String FARM = "/api/v1/farms/" + FARM_ID;
    static final String ZONE = FARM + "/zones/e0000000-0000-0000-0000-000000000003";
    static final String BLOCK_ID = "d0000000-0000-0000-0000-000000000001";
    static final String MANAGER = "b0000000-0000-0000-0000-000000000002";
    static final String SUPERVISOR = "b0000000-0000-0000-0000-000000000003";
    static final String OPERATOR = "b0000000-0000-0000-0000-000000000004";
    static final LocalDate TODAY = LocalDate.now(ZoneId.of("Asia/Jakarta"));

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void enableModules() {
        jdbc.update("update org_module_configs set enabled = true where organization_id = "
                + "'a0000000-0000-0000-0000-000000000001'::uuid and module_key in ('crop_plantation', 'commerce_b2b')");
    }

    private ResultActions send(String user, String url, String body) throws Exception {
        return mvc.perform(post(url).with(jwt().jwt(j -> j.subject(user)))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions read(String user, String url) throws Exception {
        return mvc.perform(get(url).with(jwt().jwt(j -> j.subject(user))));
    }

    @Test
    void soilTestsAndBalance_areAccessibleAndOldApplicationRouteIsGone() throws Exception {
        String soilBody = "{\"zoneId\":\"e0000000-0000-0000-0000-000000000003\",\"sampleDate\":\"" + TODAY + "\","
                + "\"availableN\":50,\"availableP\":10,\"availableK\":20,\"pkBasis\":\"oxide\","
                + "\"source\":\"manual\",\"quality\":\"measured\"}";
        send(OPERATOR, FARM + "/soil-tests", soilBody).andExpect(status().isForbidden());
        send(SUPERVISOR, FARM + "/soil-tests", soilBody).andExpect(status().isCreated());
        read(OPERATOR, ZONE + "/soil-tests").andExpect(status().isOk());
        read(OPERATOR, ZONE + "/nutrient-balance").andExpect(status().isOk());

        // Dropped in favor of block fertilizer ledger
        read(OPERATOR, ZONE + "/nutrient-applications").andExpect(status().isNotFound());
    }

    @Test
    void scopeAndModuleGateSoilNutrientEndpoints() throws Exception {
        jdbc.update("update farm_memberships set scopes = array['livestock'] where user_id = ?::uuid", OPERATOR);
        read(OPERATOR, ZONE + "/nutrient-balance").andExpect(status().isForbidden());
        read(OPERATOR, ZONE + "/soil-tests").andExpect(status().isForbidden());

        jdbc.update("update org_module_configs set enabled = false where module_key = 'crop_plantation'");
        read(SUPERVISOR, ZONE + "/nutrient-balance").andExpect(status().isForbidden());
        read(SUPERVISOR, ZONE + "/soil-tests").andExpect(status().isForbidden());
    }

    private UUID insertNullUnitEntry() {
        UUID entryId = UUID.randomUUID();
        jdbc.update("insert into block_nutrient_entries (id, farm_id, block_id, kind, entry_date, n_kg, p_kg, k_kg,"
                        + " pk_unit, recorded_by) values (?, ?::uuid, ?::uuid, 'purchased_input', ?, 10, 5, 5, null, ?::uuid)",
                entryId, FARM_ID, BLOCK_ID, TODAY, SUPERVISOR);
        return entryId;
    }

    private UUID createTransferAndGetCreditId() throws Exception {
        String batchBody = """
                {"batchCode":"C-%s","form":"solid","startedOn":"%s","outputQuantity":100,"lines":[
                  {"sourceKind":"internal_manure","itemLabel":"Manure","quantity":100,"unitCost":500,
                   "nPct":2,"pPct":1,"kPct":1}]}
                """.formatted(UUID.randomUUID(), TODAY.minusDays(30));
        String batchRes = send(SUPERVISOR, FARM + "/fertilizer/batches", batchBody)
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String batchId = com.jayway.jsonpath.JsonPath.read(batchRes, "$.id");
        send(SUPERVISOR, FARM + "/fertilizer/batches/" + batchId + "/qa-logs",
                "{\"temperatureC\":32,\"moisturePct\":35,\"cnRatio\":18}").andExpect(status().isCreated());
        send(MANAGER, FARM + "/fertilizer/batches/" + batchId + "/disposition",
                "{\"to\":\"INTERNAL_READY\",\"reason\":\"ok\"}").andExpect(status().isOk());
        send(SUPERVISOR, FARM + "/fertilizer/internal-transfers",
                "{\"batchId\":\"" + batchId + "\",\"blockId\":\"" + BLOCK_ID + "\",\"quantity\":50,\"transferDate\":\""
                        + TODAY + "\"}").andExpect(status().isCreated());
        return jdbc.queryForObject("select id from fertilizer_nutrient_credits where batch_id = ?::uuid",
                UUID.class, batchId);
    }

    @Test
    void confirmEntryPkUnit_worksOnceForSupervisor() throws Exception {
        UUID entryId = insertNullUnitEntry();
        String url = FARM + "/fertilizer/nutrient-entries/" + entryId + "/confirm-pk-unit";
        send(OPERATOR, url, "{\"pkUnit\":\"oxide\"}").andExpect(status().isForbidden());
        send(SUPERVISOR, url, "{\"pkUnit\":\"p2o5\"}").andExpect(status().isBadRequest());
        send(SUPERVISOR, url, "{\"pkUnit\":\"oxide\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(entryId.toString()));
        send(SUPERVISOR, url, "{\"pkUnit\":\"element\"}").andExpect(status().isConflict());
    }

    @Test
    void confirmCreditPkUnit_worksOnceForSupervisor() throws Exception {
        UUID creditId = createTransferAndGetCreditId();
        String creditUrl = FARM + "/fertilizer/nutrient-credits/" + creditId + "/confirm-pk-unit";
        send(OPERATOR, creditUrl, "{\"pkUnit\":\"element\"}").andExpect(status().isForbidden());
        send(SUPERVISOR, creditUrl, "{\"pkUnit\":\"oxide\"}").andExpect(status().isOk());
        send(SUPERVISOR, creditUrl, "{\"pkUnit\":\"element\"}").andExpect(status().isConflict());
    }

    @Test
    void triggerForbidsArbitraryUpdateOnBlockNutrientEntries() {
        UUID entryId = insertNullUnitEntry();
        assertThrows(org.springframework.dao.DataAccessException.class,
                () -> jdbc.update("update block_nutrient_entries set n_kg = 99 where id = ?", entryId));
    }

    @Test
    void triggerForbidsArbitraryUpdateOnFertilizerNutrientCredits() throws Exception {
        UUID creditId = createTransferAndGetCreditId();
        assertThrows(org.springframework.dao.DataAccessException.class,
                () -> jdbc.update("update fertilizer_nutrient_credits set n_kg = 99 where id = ?", creditId));
    }
}
