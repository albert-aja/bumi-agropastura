package com.bumi.agropastura.loss;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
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
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
abstract class LossApiSupport {

    static final String ORG = "a0000000-0000-0000-0000-000000000001";
    static final String FARM = "c0000000-0000-0000-0000-000000000001";
    static final String FARM_API = "/api/v1/farms/" + FARM;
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
        jdbc.update("update org_module_configs set enabled = true where organization_id = ?::uuid"
                + " and module_key in ('livestock', 'inventory', 'aquaculture')", ORG);
    }

    void rule(String type, Integer minQuantity, Integer minKg) {
        jdbc.update("insert into loss_rules (organization_id, loss_type, enabled, min_quantity, min_kg, updated_by)"
                        + " values (?::uuid, ?, true, ?, ?, ?::uuid) on conflict (organization_id, loss_type) do update"
                        + " set enabled = true, min_quantity = excluded.min_quantity, min_kg = excluded.min_kg",
                ORG, type, minQuantity, minKg, SUPERVISOR);
    }

    int reviews(String subject) {
        return jdbc.queryForObject("select count(*) from loss_reviews where subject_id = ?::uuid", Integer.class,
                subject);
    }

    ResultActions send(String user, String url, String body) throws Exception {
        return mvc.perform(post(url).with(jwt().jwt(j -> j.subject(user)))
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content(body.replace('\'', '"')));
    }

    static String idOf(ResultActions r) throws Exception {
        r.andExpect(status().isCreated());
        return JsonPath.read(r.andReturn().getResponse().getContentAsString(), "$.id");
    }

    static String suffix() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    String group(String species, int head) throws Exception {
        String pen = idOf(send(SUPERVISOR, FARM_API + "/pens", "{'code':'P-" + suffix()
                + "','name':'Barn','quarantine':false}"));
        return idOf(send(SUPERVISOR, FARM_API + "/animal-groups", "{'code':'G-" + suffix() + "','name':'Herd',"
                + "'species':'" + species + "','penId':'" + pen + "','initialHead':" + head + "}"));
    }

    /** The death call the mobile app uses. */
    void death(String group, UUID id, int head, OffsetDateTime at) throws Exception {
        send(OPERATOR, FARM_API + "/animal-groups/" + group + "/events", "{'id':'" + id
                + "','type':'mortality','head':" + head + ",'observedAt':'" + at + "'}")
                .andExpect(status().is2xxSuccessful());
    }

    void death(String group, int head) throws Exception {
        death(group, UUID.randomUUID(), head, OffsetDateTime.now().minusSeconds(5));
    }

    /** The death call the web uses. */
    void webDeath(String group, int head, LocalDate on) throws Exception {
        send(OPERATOR, FARM_API + "/livestock/head-events", "{'groupId':'" + group
                + "','eventType':'death','heads':" + head + ",'eventDate':'" + on + "'}")
                .andExpect(status().isCreated());
    }

    int heads(String group) {
        return jdbc.queryForObject("select initial_head + coalesce((select sum(livestock_head_delta(e))"
                + " from livestock_events e where e.group_id = g.id), 0) from animal_groups g where g.id = ?::uuid",
                Integer.class, group);
    }
}
