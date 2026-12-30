package com.bumi.agropastura;

import com.bumi.agropastura.service.IdempotencyService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Mobile Phase 2: work orders, configurable field reports, resumable photo upload. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false",
        "bumi.attachments.dir=target/test-attachments"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class FieldOpsApiTest {

    static final String ALPHA = "/api/v1/farms/c0000000-0000-0000-0000-000000000001";
    static final String BRAVO = "/api/v1/farms/c0000000-0000-0000-0000-000000000002";
    static final String SUPERVISOR = "b0000000-0000-0000-0000-000000000003";
    static final String OPERATOR = "b0000000-0000-0000-0000-000000000004";
    static final String ORDER = "/work-orders/00000000-0000-0000-0010-000000000101";
    static final String ITEM_1 = "/checklist/00000000-0000-0000-0010-000000000201";
    static final String ITEM_2 = "/checklist/00000000-0000-0000-0010-000000000202";
    static final String PROBLEM = "00000000-0000-0000-0010-000000000001";

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;

    ResultActions send(String user, String url, String body) throws Exception {
        return mvc.perform(post(url).with(jwt().jwt(j -> j.subject(user)))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void workOrder_movesForwardOnly_andRepeatsAreNoOps() throws Exception {
        String start = "{\"at\":\"2026-04-01T08:00:00Z\"}";
        String done = "{\"done\":true,\"at\":\"2026-04-01T09:00:00Z\"}";
        String finish = "{\"at\":\"2026-04-01T10:00:00Z\",\"note\":\"ok\"}";

        send(OPERATOR, ALPHA + ORDER + "/complete", finish).andExpect(status().isConflict());
        send(OPERATOR, ALPHA + ORDER + "/begin", start).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("in_progress"));
        send(OPERATOR, ALPHA + ORDER + "/begin", "{\"at\":\"2026-04-02T08:00:00Z\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.startedAt").value("2026-04-01T08:00:00Z"));
        send(OPERATOR, ALPHA + ORDER + "/complete", finish).andExpect(status().isConflict());
        send(OPERATOR, ALPHA + ORDER + ITEM_1, done).andExpect(status().isOk());
        send(OPERATOR, ALPHA + ORDER + ITEM_2, done).andExpect(status().isOk());
        send(OPERATOR, ALPHA + ORDER + "/complete", finish).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("completed"));
        send(OPERATOR, ALPHA + ORDER + "/complete", finish).andExpect(status().isOk());
        send(OPERATOR, ALPHA + ORDER + "/begin", start).andExpect(status().isConflict());
    }

    @Test
    void workOrder_rolesAndFarmIsolation() throws Exception {
        String create = "{\"title\":\"Weed row 3\",\"assignedTo\":\"" + SUPERVISOR + "\"}";
        send(OPERATOR, ALPHA + "/work-orders", create).andExpect(status().isForbidden());
        send(OPERATOR, BRAVO + "/work-orders", create).andExpect(status().isForbidden());
        String id = send(SUPERVISOR, ALPHA + "/work-orders", create).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString().replaceAll(".*\"id\":\"([^\"]+)\".*", "$1");
        send(OPERATOR, ALPHA + "/work-orders/" + id + "/begin", "{\"at\":\"2026-04-01T08:00:00Z\"}")
                .andExpect(status().isForbidden());
        send(SUPERVISOR, ALPHA + "/work-orders/" + id + "/begin", "{\"at\":\"2099-01-01T00:00:00Z\"}")
                .andExpect(status().isBadRequest());
    }

    @Test
    void fieldReport_validatesAgainstTemplate_andDeduplicatesOnId() throws Exception {
        mvc.perform(get(ALPHA + "/report-templates").with(jwt().jwt(j -> j.subject(OPERATOR))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].code").value("PROBLEM"))
                .andExpect(jsonPath("$[0].fields[0].options[0]").value("pest"));

        String id = UUID.randomUUID().toString();
        String report = """
                {"id":"%s","templateId":"%s","observedAt":"2026-04-01T08:00:00Z",
                 "answers":{"category":"leak","description":"Pipe split"},"latitude":-6.5,"longitude":107.1}
                """.formatted(id, PROBLEM);
        send(OPERATOR, ALPHA + "/field-reports", report.replace("\"leak\"", "\"fire\""))
                .andExpect(status().isBadRequest());
        send(OPERATOR, ALPHA + "/field-reports", report).andExpect(status().isCreated());
        send(OPERATOR, ALPHA + "/field-reports", report).andExpect(status().isCreated());
        send(OPERATOR, ALPHA + "/field-reports", report.replace("Pipe split", "Other"))
                .andExpect(status().isConflict());
        send(OPERATOR, ALPHA + "/report-templates", "{}").andExpect(status().is4xxClientError());
    }

    @Test
    void upload_resumesByOffset_andChecksHash() throws Exception {
        byte[] file = new byte[300 * 1024];
        new java.util.Random(7).nextBytes(file);
        System.arraycopy(PHOTO, 0, file, 0, PHOTO.length); // a readable photo, padded to span two chunks
        String init = """
                {"clientId":"%s","subjectType":"work_order","subjectId":"00000000-0000-0000-0010-000000000101",
                 "fileName":"a.jpg","contentType":"image/jpeg","byteSize":%d,"sha256":"%s"}
                """.formatted(UUID.randomUUID(), file.length, IdempotencyService.sha256Hex(file));
        String id = send(OPERATOR, ALPHA + "/attachments/init", init).andExpect(status().isOk())
                .andExpect(jsonPath("$.receivedBytes").value(0))
                .andReturn().getResponse().getContentAsString().replaceAll(".*\"id\":\"([^\"]+)\".*", "$1");
        String url = ALPHA + "/attachments/" + id;
        int cut = 256 * 1024;

        chunk(url, 0, Arrays.copyOfRange(file, 0, cut)).andExpect(status().isOk());
        send(OPERATOR, url + "/complete", "").andExpect(status().isConflict());
        chunk(url, 0, Arrays.copyOfRange(file, 0, cut)).andExpect(status().isConflict());
        send(OPERATOR, ALPHA + "/attachments/init", init).andExpect(jsonPath("$.receivedBytes").value(cut));
        chunk(url, cut, Arrays.copyOfRange(file, cut, file.length)).andExpect(status().isOk());
        send(OPERATOR, url + "/complete", "").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("complete"));
        send(SUPERVISOR, url + "/complete", "").andExpect(status().isForbidden());
    }

    ResultActions chunk(String url, long offset, byte[] bytes) throws Exception {
        return mvc.perform(put(url + "/chunks?offset=" + offset).with(jwt().jwt(j -> j.subject(OPERATOR)))
                .contentType(MediaType.APPLICATION_OCTET_STREAM).content(bytes));
    }

    static final String MANAGER = "b0000000-0000-0000-0000-000000000002";
    static final String TRACTOR_ID = "00000000-0000-0000-0020-000000000001";
    static final String HERD_ID = "00000000-0000-0000-0012-000000000101";

    String createOrder(String extra) throws Exception {
        return send(SUPERVISOR, ALPHA + "/work-orders", "{\"title\":\"T\"" + extra + "}")
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString().replaceAll(".*\"id\":\"([^\"]+)\".*", "$1");
    }

    ResultActions orders(String user) throws Exception {
        return mvc.perform(get(ALPHA + "/work-orders").with(jwt().jwt(j -> j.subject(user))));
    }

    @Test
    void create_withEquipmentOrHerdTarget_returnsTargetName() throws Exception {
        String tractor = createOrder(",\"equipmentId\":\"" + TRACTOR_ID + "\"");
        String herd = createOrder(",\"groupId\":\"" + HERD_ID + "\"");
        orders(OPERATOR)
                .andExpect(jsonPath("$[?(@.id=='" + tractor + "')].targetName").value("Tractor 1"))
                .andExpect(jsonPath("$[?(@.id=='" + tractor + "')].equipmentId").value(TRACTOR_ID))
                .andExpect(jsonPath("$[?(@.id=='" + herd + "')].targetName").value("Dairy herd A"))
                .andExpect(jsonPath("$[?(@.id=='" + herd + "')].createdAt").isNotEmpty());
        mvc.perform(get(ALPHA + "/work-orders").param("updatedSince", "2020-01-01T00:00:00Z")
                .with(jwt().jwt(j -> j.subject(OPERATOR)))).andExpect(status().isOk());
    }

    @Test
    void create_refusesBadTargetsAndAssignee() throws Exception {
        String url = ALPHA + "/work-orders";
        send(SUPERVISOR, url, "{\"title\":\"T\",\"equipmentId\":\"" + TRACTOR_ID + "\",\"groupId\":\""
                + HERD_ID + "\"}").andExpect(status().isBadRequest());
        send(MANAGER, BRAVO + "/work-orders", "{\"title\":\"T\",\"equipmentId\":\"" + TRACTOR_ID + "\"}")
                .andExpect(status().isForbidden());
        send(MANAGER, BRAVO + "/work-orders", "{\"title\":\"T\",\"groupId\":\"" + HERD_ID + "\"}")
                .andExpect(status().isForbidden());
        send(SUPERVISOR, url, "{\"title\":\"T\",\"assignedTo\":\"" + UUID.randomUUID() + "\"}")
                .andExpect(status().isBadRequest());
    }

    @Test
    void create_checklistHint_isTrimmed_andBlankBecomesNull() throws Exception {
        String url = ALPHA + "/work-orders";
        String items = "[{\"label\":\"A\",\"watchOut\":\"  Do not guess  \"},"
                + "{\"label\":\"B\",\"watchOut\":\"   \"},{\"label\":\"C\"}]";
        String id = createOrder(",\"checklist\":" + items);
        String row = "$[?(@.id=='" + id + "')]";
        orders(OPERATOR)
                .andExpect(jsonPath(row + ".checklist[0].watchOut").value("Do not guess"))
                .andExpect(jsonPath(row + ".checklist[1].watchOut").value((Object) null))
                .andExpect(jsonPath(row + ".checklist[2].watchOut").value((Object) null));
        send(SUPERVISOR, url, "{\"title\":\"T\",\"checklist\":[{\"label\":\"A\",\"watchOut\":\""
                + "x".repeat(201) + "\"}]}").andExpect(status().isBadRequest());
    }

    @Test
    void cancel_onlyFromOpenStates() throws Exception {
        String order = ALPHA + "/work-orders/00000000-0000-0000-0010-000000000102";
        send(OPERATOR, order + "/cancel", "").andExpect(status().isForbidden());
        send(SUPERVISOR, order + "/cancel", "").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("cancelled"));
        send(SUPERVISOR, order + "/cancel", "").andExpect(status().isConflict());
        send(OPERATOR, order + "/begin", "{\"at\":\"2026-04-01T08:00:00Z\"}").andExpect(status().isConflict());

        String done = ALPHA + "/work-orders/" + createOrder("");
        send(OPERATOR, done + "/begin", "{\"at\":\"2026-04-01T08:00:00Z\"}").andExpect(status().isOk());
        send(OPERATOR, done + "/complete", "{\"at\":\"2026-04-01T09:00:00Z\"}").andExpect(status().isOk());
        send(SUPERVISOR, done + "/cancel", "").andExpect(status().isConflict());
    }

    static final String PROBLEM_V2 = "00000000-0000-0000-0010-000000000011";

    ResultActions templates(String query) throws Exception {
        return mvc.perform(get(ALPHA + "/report-templates" + query).with(jwt().jwt(j -> j.subject(OPERATOR))));
    }

    @Test
    void templates_latestCarriesLabels_allKeepsHistory() throws Exception {
        templates("").andExpect(jsonPath("$[0].code").value("PROBLEM"))
                .andExpect(jsonPath("$[0].version").value(2))
                .andExpect(jsonPath("$[0].global").value(true))
                .andExpect(jsonPath("$[0].fields[0].options[0]").value("pest"))
                .andExpect(jsonPath("$[0].fields[0].optionLabels.pest.labelId").value("Hama"));
        templates("?all=true").andExpect(jsonPath("$[1].code").value("PROBLEM"))
                .andExpect(jsonPath("$[1].version").value(1))
                .andExpect(jsonPath("$[1].fields[0].optionLabels").doesNotExist());
    }

    @Test
    void publish_optionLabels() throws Exception {
        String form = "{\"code\":\"NEWFORM\",\"kind\":\"report\",\"nameEn\":\"N\",\"nameId\":\"N\","
                + "\"fields\":[{\"key\":\"c\",\"type\":\"%s\",\"required\":true,\"labelEn\":\"C\",\"labelId\":\"C\"%s}]}";
        String url = ALPHA + "/report-templates";
        String options = ",\"options\":[\"a\"]";
        send(MANAGER, url, form.formatted("choice", options)).andExpect(status().isCreated());
        send(MANAGER, url, form.formatted("choice", options + ",\"optionLabels\":{\"a\":{\"labelEn\":\"A\",\"labelId\":\"\"}}"))
                .andExpect(status().isCreated());
        send(MANAGER, url, form.formatted("choice", options + ",\"optionLabels\":{\"b\":{\"labelEn\":\"B\"}}"))
                .andExpect(status().isBadRequest());
        send(MANAGER, url, form.formatted("text", ",\"optionLabels\":{\"a\":{\"labelEn\":\"A\"}}"))
                .andExpect(status().isBadRequest());
        send(MANAGER, url, form.formatted("choice", options + ",\"optionLabels\":{\"a\":null}"))
                .andExpect(status().isBadRequest());
        send(SUPERVISOR, url, form.formatted("choice", options)).andExpect(status().isForbidden());
    }

    @Test
    void submit_acceptsRawCodeOnly() throws Exception {
        String report = "{\"id\":\"%s\",\"templateId\":\"" + PROBLEM_V2 + "\",\"observedAt\":\"2026-04-01T08:00:00Z\","
                + "\"answers\":{\"category\":\"%s\",\"description\":\"x\"}}";
        send(OPERATOR, ALPHA + "/field-reports", report.formatted(UUID.randomUUID(), "pest")).andExpect(status().isCreated());
        send(OPERATOR, ALPHA + "/field-reports", report.formatted(UUID.randomUUID(), "Hama")).andExpect(status().isBadRequest());
    }

    static final String ORDER_ID = "00000000-0000-0000-0010-000000000101";
    static final byte[] PHOTO = TestPhotos.jpeg();

    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;

    String initPhoto(String subjectType, String subjectId) throws Exception {
        String init = """
                {"clientId":"%s","subjectType":"%s","subjectId":"%s",
                 "fileName":"a.jpg","contentType":"image/jpeg","byteSize":%d,"sha256":"%s"}
                """.formatted(UUID.randomUUID(), subjectType, subjectId, PHOTO.length, IdempotencyService.sha256Hex(PHOTO));
        return send(OPERATOR, ALPHA + "/attachments/init", init).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString().replaceAll(".*\"id\":\"([^\"]+)\".*", "$1");
    }

    String uploadPhoto(String subjectType, String subjectId) throws Exception {
        String id = initPhoto(subjectType, subjectId);
        chunk(ALPHA + "/attachments/" + id, 0, PHOTO).andExpect(status().isOk());
        send(OPERATOR, ALPHA + "/attachments/" + id + "/complete", "").andExpect(status().isOk());
        return id;
    }

    ResultActions content(String user, String farm, String id) throws Exception {
        return mvc.perform(get(farm + "/attachments/" + id + "/content").with(jwt().jwt(j -> j.subject(user))));
    }

    @Test
    void content_streamsBytesWithHeaders() throws Exception {
        String id = uploadPhoto("work_order", ORDER_ID);
        content(SUPERVISOR, ALPHA, id).andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().bytes(PHOTO))
                .andExpect(header().string("Content-Type", "image/jpeg"))
                .andExpect(header().string("Content-Length", String.valueOf(PHOTO.length)))
                .andExpect(header().string("Content-Disposition", "inline"))
                .andExpect(header().string("Cache-Control", "max-age=300, private"));
    }

    @Test
    void content_isFarmScoped_andNeedsCompletion() throws Exception {
        String id = uploadPhoto("work_order", ORDER_ID);
        content(MANAGER, BRAVO, id).andExpect(status().isForbidden());
        content(UUID.randomUUID().toString(), ALPHA, id).andExpect(status().isForbidden());
        content(OPERATOR, ALPHA, UUID.randomUUID().toString()).andExpect(status().isForbidden());
        content(OPERATOR, ALPHA, initPhoto("work_order", ORDER_ID)).andExpect(status().isConflict());
        java.nio.file.Files.delete(java.nio.file.Path.of("target/test-attachments", id));
        content(OPERATOR, ALPHA, id).andExpect(status().isNotFound());
    }

    @Test
    void lists_exposeCompletePhotosOnly() throws Exception {
        jdbc.update("update work_orders set updated_at = '2000-01-01T00:00:00Z' where id = ?::uuid", ORDER_ID);
        String done = uploadPhoto("work_order", ORDER_ID);
        initPhoto("work_order", ORDER_ID);
        String order = "$[?(@.id=='" + ORDER_ID + "')]";
        orders(OPERATOR)
                .andExpect(jsonPath(order + ".attachments[0].id").value(done))
                .andExpect(jsonPath(order + ".attachments[0].contentType").value("image/jpeg"))
                .andExpect(jsonPath(order + ".attachments.length()").value(1));
        assertTrue(jdbc.queryForObject("select updated_at > '2001-01-01' from work_orders where id = ?::uuid",
                Boolean.class, ORDER_ID));

        String report = UUID.randomUUID().toString();
        send(OPERATOR, ALPHA + "/field-reports", ("{\"id\":\"%s\",\"templateId\":\"" + PROBLEM_V2 + "\","
                + "\"observedAt\":\"2026-04-01T08:00:00Z\",\"answers\":{\"category\":\"pest\",\"description\":\"x\"}}")
                .formatted(report)).andExpect(status().isCreated());
        String photo = uploadPhoto("field_report", report);
        mvc.perform(get(ALPHA + "/field-reports").with(jwt().jwt(j -> j.subject(OPERATOR))))
                .andExpect(jsonPath("$[?(@.id=='" + report + "')].attachments[0].id").value(photo))
                .andExpect(jsonPath("$[?(@.id=='" + report + "')].createdAt").isNotEmpty());
    }

    @Test
    void create_targetNeedsItsOwnScopeAndModule() throws Exception {
        String url = ALPHA + "/work-orders";
        String tractor = "{\"title\":\"T\",\"equipmentId\":\"" + TRACTOR_ID + "\"}";
        String herd = "{\"title\":\"T\",\"groupId\":\"" + HERD_ID + "\"}";
        jdbc.update("update farm_memberships set scopes = '{field_ops,crop}' where user_id = ?::uuid", SUPERVISOR);
        send(SUPERVISOR, url, tractor).andExpect(status().isForbidden());
        send(SUPERVISOR, url, herd).andExpect(status().isForbidden());
        send(SUPERVISOR, url, "{\"title\":\"T\"}").andExpect(status().isCreated());
        jdbc.update("update org_module_configs set enabled = false where module_key = 'livestock'");
        send(MANAGER, url, herd).andExpect(status().isForbidden());
        send(MANAGER, url, tractor).andExpect(status().isCreated());
    }

    @Test
    void fieldOperationsRequireFieldOpsScope() throws Exception {
        jdbc.update("update farm_memberships set scopes = '{crop}' where user_id = ?::uuid", SUPERVISOR);
        mvc.perform(get(ALPHA + "/work-orders").with(jwt().jwt(j -> j.subject(SUPERVISOR))))
                .andExpect(status().isForbidden());
    }
}
