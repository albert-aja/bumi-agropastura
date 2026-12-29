package com.bumi.agropastura;

import com.bumi.agropastura.coldchain.ColdChainDtos.ColdChainLotCreateRequest;
import com.bumi.agropastura.coldchain.ColdChainService;
import com.bumi.agropastura.livestock.HerdProfileService;
import com.bumi.agropastura.livestock.HerdProfileService.AssignProfileRequest;
import com.bumi.agropastura.service.ConflictException;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Base Freeze PR B integration tests:
 *  - Complete Fertilizer Idempotency-Key coverage
 *  - Inventory reservation consumer match
 *  - Halal-estate & porcine (PIG) isolation guard
 *  - Explicit pk_unit & mixed-basis guard on seasonal nutrient plans
 */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class BaseIntegrityPrBTest {

    static final UUID ORG = UUID.fromString("a0000000-0000-0000-0000-000000000001");
    static final UUID FARM = UUID.fromString("c0000000-0000-0000-0000-000000000001");
    static final String MANAGER = "b0000000-0000-0000-0000-000000000002";
    static final String SUPERVISOR = "b0000000-0000-0000-0000-000000000003";
    static final UUID BLOCK = UUID.fromString("d0000000-0000-0000-0000-000000000001");
    static final UUID ZONE_A = UUID.fromString("e0000000-0000-0000-0000-000000000001");
    static final UUID ZONE_B = UUID.fromString("e0000000-0000-0000-0000-000000000002");

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired HerdProfileService herdProfiles;
    @Autowired ColdChainService coldChain;

    @Test
    void fertilizerWrites_idempotencyKeyReplaysAndRejectsMismatch() throws Exception {
        jdbc.update("update organization_modules set enabled = true where organization_id = ? and module_key in ('inventory','commerce_b2b')", ORG);
        String base = "/api/v1/farms/" + FARM + "/fertilizer";
        LocalDate start = LocalDate.now().minusDays(40);

        // 1. Batch creation
        String batchBody = """
                {"batchCode":"PRB-IDEM-1","form":"solid","producedQuantity":1000,"uomCode":"kg",
                 "startedOn":"%s","estNPct":2.0,"estPPct":1.0,"estKPct":1.0}
                """.formatted(start);
        String b1 = mvc.perform(post(base + "/batches")
                        .header("Idempotency-Key", "prb-batch-1")
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR)))
                        .contentType(MediaType.APPLICATION_JSON).content(batchBody))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String b2 = mvc.perform(post(base + "/batches")
                        .header("Idempotency-Key", "prb-batch-1")
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR)))
                        .contentType(MediaType.APPLICATION_JSON).content(batchBody))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<String>read(b2, "$.id")).isEqualTo(JsonPath.<String>read(b1, "$.id"));
        String batchId = JsonPath.read(b1, "$.id");

        // Same key with different payload -> 409 Conflict
        mvc.perform(post(base + "/batches")
                        .header("Idempotency-Key", "prb-batch-1")
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(batchBody.replace("PRB-IDEM-1", "PRB-IDEM-DIFF")))
                .andExpect(status().isConflict());

        // 2. QA log
        String qaBody = """
                {"temperatureC":35,"moisturePct":40,"cnRatio":18,"sampledAt":"%sT08:00:00Z"}
                """.formatted(LocalDate.now());
        String qa1 = mvc.perform(post(base + "/batches/" + batchId + "/qa-logs")
                        .header("Idempotency-Key", "prb-qa-1")
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR)))
                        .contentType(MediaType.APPLICATION_JSON).content(qaBody))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String qa2 = mvc.perform(post(base + "/batches/" + batchId + "/qa-logs")
                        .header("Idempotency-Key", "prb-qa-1")
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR)))
                        .contentType(MediaType.APPLICATION_JSON).content(qaBody))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<String>read(qa2, "$.id")).isEqualTo(JsonPath.<String>read(qa1, "$.id"));

        // 3. Disposition release
        String dispBody = """
                {"disposition":"RELEASED_INTERNAL_AND_COMMERCIAL","reason":"QA ok"}
                """;
        mvc.perform(post(base + "/batches/" + batchId + "/disposition")
                        .header("Idempotency-Key", "prb-disp-1")
                        .with(jwt().jwt(j -> j.subject(MANAGER)))
                        .contentType(MediaType.APPLICATION_JSON).content(dispBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.disposition").value("RELEASED_INTERNAL_AND_COMMERCIAL"));
        mvc.perform(post(base + "/batches/" + batchId + "/disposition")
                        .header("Idempotency-Key", "prb-disp-1")
                        .with(jwt().jwt(j -> j.subject(MANAGER)))
                        .contentType(MediaType.APPLICATION_JSON).content(dispBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.disposition").value("RELEASED_INTERNAL_AND_COMMERCIAL"));

        // 4. SKU creation
        String skuBody = """
                {"code":"PRB-SKU-25","name":"Compost 25kg","form":"solid","packSize":25,"uomCode":"kg","unitPrice":50000,"currency":"IDR"}
                """;
        String sku1 = mvc.perform(post(base + "/skus")
                        .header("Idempotency-Key", "prb-sku-1")
                        .with(jwt().jwt(j -> j.subject(MANAGER)))
                        .contentType(MediaType.APPLICATION_JSON).content(skuBody))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String sku2 = mvc.perform(post(base + "/skus")
                        .header("Idempotency-Key", "prb-sku-1")
                        .with(jwt().jwt(j -> j.subject(MANAGER)))
                        .contentType(MediaType.APPLICATION_JSON).content(skuBody))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<String>read(sku2, "$.id")).isEqualTo(JsonPath.<String>read(sku1, "$.id"));
        String skuId = JsonPath.read(sku1, "$.id");

        // 5. Packing run
        String packBody = """
                {"batchId":"%s","skuId":"%s","packsProduced":10,"bulkConsumed":255,"packedOn":"%s"}
                """.formatted(batchId, skuId, LocalDate.now());
        String p1 = mvc.perform(post(base + "/packing-runs")
                        .header("Idempotency-Key", "prb-pack-1")
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR)))
                        .contentType(MediaType.APPLICATION_JSON).content(packBody))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String p2 = mvc.perform(post(base + "/packing-runs")
                        .header("Idempotency-Key", "prb-pack-1")
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR)))
                        .contentType(MediaType.APPLICATION_JSON).content(packBody))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<String>read(p2, "$.id")).isEqualTo(JsonPath.<String>read(p1, "$.id"));

        // 6. Reservation
        String resBody = """
                {"type":"internal_block","batchId":"%s","blockId":"%s","quantity":100}
                """.formatted(batchId, BLOCK);
        String r1 = mvc.perform(post(base + "/reservations")
                        .header("Idempotency-Key", "prb-res-1")
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR)))
                        .contentType(MediaType.APPLICATION_JSON).content(resBody))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String r2 = mvc.perform(post(base + "/reservations")
                        .header("Idempotency-Key", "prb-res-1")
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR)))
                        .contentType(MediaType.APPLICATION_JSON).content(resBody))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<String>read(r2, "$.id")).isEqualTo(JsonPath.<String>read(r1, "$.id"));
    }

    @Test
    void inventoryReservation_consumerMismatchRejected_matchingConsumerSucceeds() throws Exception {
        String inv = "/api/v1/farms/" + FARM + "/inventory";

        String itemRes = mvc.perform(post(inv + "/items")
                        .with(jwt().jwt(j -> j.subject(MANAGER)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sku":"PRB-ITEM-1","name":"PRB Urea","category":"fertilizer","uomCode":"kg"}
                                """))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String itemId = JsonPath.read(itemRes, "$.id");

        String binRes = mvc.perform(post(inv + "/bins")
                        .with(jwt().jwt(j -> j.subject(MANAGER)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"PRB-BIN-1","name":"PRB Store"}
                                """))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String binId = JsonPath.read(binRes, "$.id");

        mvc.perform(post(inv + "/receipts")
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"itemId":"%s","binId":"%s","lotCode":"LOT-PRB-1","quantity":100}
                                """.formatted(itemId, binId)))
                .andExpect(status().isCreated());

        // Reserve 40 kg for ZONE_A
        String resJson = mvc.perform(post(inv + "/reservations")
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"itemId":"%s","quantity":40,"referenceType":"zone","referenceId":"%s"}
                                """.formatted(itemId, ZONE_A)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String reservationId = JsonPath.read(resJson, "$.id");

        // Drawing against that reservation for ZONE_B must fail with 409 RESERVATION_CONSUMER_MISMATCH
        mvc.perform(post(inv + "/issues")
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"itemId":"%s","quantity":40,"referenceType":"zone","referenceId":"%s","reservationId":"%s"}
                                """.formatted(itemId, ZONE_B, reservationId)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("RESERVATION_CONSUMER_MISMATCH")));

        // Drawing against that reservation for ZONE_A succeeds
        mvc.perform(post(inv + "/issues")
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"itemId":"%s","quantity":40,"referenceType":"zone","referenceId":"%s","reservationId":"%s"}
                                """.formatted(itemId, ZONE_A, reservationId)))
                .andExpect(status().isCreated());
    }

    @Test
    void porcineGuard_blockedOnDefaultAndHalal_allowedWhenOptedInOnNonHalal() throws Exception {
        UUID penId = jdbc.queryForObject("select id from livestock_pens where farm_id = ? limit 1", UUID.class, FARM);
        UUID pigVersionId = jdbc.queryForObject("""
                select v.id from species_profile_versions v
                  join species_profiles p on p.id = v.species_profile_id
                 where p.code = 'PIG' order by v.version desc limit 1
                """, UUID.class);
        UUID beefProdVersionId = jdbc.queryForObject("""
                select v.id from product_profile_versions v
                  join product_profiles p on p.id = v.product_profile_id
                 where p.code = 'BEEF_CARCASS' order by v.version desc limit 1
                """, UUID.class);

        // 1. Default farm (allow_porcine=false, halal_designated=false): pig herd refused
        mvc.perform(post("/api/v1/farms/" + FARM + "/livestock/groups")
                        .with(jwt().jwt(j -> j.subject(MANAGER)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"PIG-01","name":"Porcine 1","species":"pig","penId":"%s","initialHead":10}
                                """.formatted(penId)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("PORCINE_NOT_ALLOWED_ON_FARM")));

        // 2. Halal farm: DB check constraint forbids enabling allow_porcine while halal_designated=true
        jdbc.update("update farms set halal_designated = true, allow_porcine = false where id = ?", FARM);
        assertThatThrownBy(() -> jdbc.update("update farms set allow_porcine = true where id = ?", FARM))
                .isInstanceOf(DataIntegrityViolationException.class);

        mvc.perform(post("/api/v1/farms/" + FARM + "/livestock/groups")
                        .with(jwt().jwt(j -> j.subject(MANAGER)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"PIG-02","name":"Porcine 2","species":"pig","penId":"%s","initialHead":10}
                                """.formatted(penId)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("HALAL_ESTATE_PORCINE_FORBIDDEN")));

        // 3. Opt-in on non-Halal farm: pig herd creation and PIG profile assignment succeed
        jdbc.update("update farms set halal_designated = false, allow_porcine = true where id = ?", FARM);
        String herdJson = mvc.perform(post("/api/v1/farms/" + FARM + "/livestock/groups")
                        .with(jwt().jwt(j -> j.subject(MANAGER)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"PIG-03","name":"Porcine 3","species":"pig","penId":"%s","initialHead":10}
                                """.formatted(penId)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID pigHerdId = UUID.fromString(JsonPath.read(herdJson, "$.id"));

        var assigned = herdProfiles.assign(FARM, ORG, UUID.fromString(MANAGER), pigHerdId,
                new AssignProfileRequest(pigVersionId, LocalDate.now()));
        assertThat(assigned.code()).isEqualTo("PIG");

        // 4. Flipping farm to halal_designated blocks downstream Halal cold-chain food lot from porcine herd
        jdbc.update("update farms set allow_porcine = false, halal_designated = true where id = ?", FARM);
        assertThatThrownBy(() -> herdProfiles.assign(FARM, ORG, UUID.fromString(MANAGER), pigHerdId,
                new AssignProfileRequest(pigVersionId, LocalDate.now().plusDays(1))))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("HALAL_ESTATE_PORCINE_FORBIDDEN");

        ColdChainLotCreateRequest lotReq = new ColdChainLotCreateRequest(
                UUID.randomUUID(), "HALAL-MIX-1", beefProdVersionId, pigHerdId, null,
                LocalDate.now(), 2, new BigDecimal("180"), new BigDecimal("4.0"), null);
        assertThatThrownBy(() -> coldChain.createLot(FARM, ORG, lotReq, UUID.fromString(MANAGER)))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("HALAL_ESTATE_PORCINE_FORBIDDEN");
    }

    @Test
    void nutrientPlan_exposesPkUnitAndBlocksMixedBasis() throws Exception {
        String base = "/api/v1/farms/" + FARM + "/fertilizer";
        LocalDate start = LocalDate.now().minusDays(10);
        LocalDate end = LocalDate.now().plusDays(20);

        // Create plan with explicit oxide basis
        mvc.perform(post(base + "/nutrient-plans")
                        .with(jwt().jwt(j -> j.subject(MANAGER)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"blockId":"%s","season":"PRB-2027-OX","startsOn":"%s","endsOn":"%s",
                                 "nKg":100,"pKg":50,"kKg":60,"pkUnit":"oxide"}
                                """.formatted(BLOCK, start, end)))
                .andExpect(status().isCreated());

        // Matching oxide entry succeeds and exposes pkUnit = oxide
        mvc.perform(post(base + "/nutrient-entries")
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"blockId":"%s","kind":"purchased_input","entryDate":"%s",
                                 "nKg":20,"pKg":10,"kKg":10,"pkUnit":"oxide"}
                                """.formatted(BLOCK, LocalDate.now())))
                .andExpect(status().isCreated());

        mvc.perform(get(base + "/nutrient-plans")
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].pkUnit").value("oxide"));

        // Adding an element-basis purchased_input inside the same plan window triggers MIXED_PK_UNIT_BASIS
        mvc.perform(post(base + "/nutrient-entries")
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"blockId":"%s","kind":"purchased_input","entryDate":"%s",
                                 "nKg":10,"pKg":5,"kKg":5,"pkUnit":"element"}
                                """.formatted(BLOCK, LocalDate.now())))
                .andExpect(status().isCreated());

        mvc.perform(get(base + "/nutrient-plans")
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("MIXED_PK_UNIT_BASIS")));
    }
}

