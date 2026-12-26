package com.bumi.agropastura.iot;

import com.bumi.agropastura.entity.*;
import com.bumi.agropastura.mapper.*;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456")
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class PlaceApiTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired OrganizationMapper orgs;
    @Autowired FarmMapper farms;
    @Autowired OrganizationMembershipMapper orgMembers;
    @Autowired FarmMembershipMapper farmMembers;

    Organization org; Farm farm, farm2;
    final UUID manager = UUID.randomUUID(), operator = UUID.randomUUID();

    @BeforeEach
    void fixtures() {
        for (UUID u : List.of(manager, operator)) jdbc.update("insert into auth.users(id) values (?)", u);
        org = new Organization(); org.setName("T"); orgs.insert(org);
        farm = farm("F");
        // another organisation: an org manager may see every farm of their own one
        org = new Organization(); org.setName("U"); orgs.insert(org);
        farm2 = farm("F2");
        org = orgs.selectById(farm.getOrganizationId());
        member(manager, "manager"); member(operator, "field_operator");
    }

    private Farm farm(String code) {
        Farm f = new Farm(); f.setOrganizationId(org.getId()); f.setCode(code); f.setName(code); farms.insert(f); return f;
    }

    private void member(UUID user, String role) {
        OrganizationMembership om = new OrganizationMembership();
        om.setOrganizationId(org.getId()); om.setUserId(user); om.setRole(role); orgMembers.insert(om);
        FarmMembership fm = new FarmMembership();
        fm.setFarmId(farm.getId()); fm.setUserId(user); fm.setRole(role); farmMembers.insert(fm);
    }

    private int send(MockHttpServletRequestBuilder b, UUID user, String body) throws Exception {
        if (body != null) b.contentType(MediaType.APPLICATION_JSON).content(body);
        return mvc.perform(b.with(jwt().jwt(j -> j.subject(user.toString())))).andReturn().getResponse().getStatus();
    }

    private String url(Farm f, String rest) { return "/api/v1/farms/" + f.getId() + rest; }

    private UUID tank(Farm f, String code) {
        return jdbc.queryForObject("insert into tanks(farm_id, code, name, contents, capacity_l) " +
                "values (?, ?, 'Old', 'water', 1000) returning id", UUID.class, f.getId(), code);
    }

    private static final String TANK = "{\"code\":\"T1\",\"name\":\"Main\",\"contents\":\"water\",\"capacityL\":5000}";

    @Test
    void placesRequireTheirDomainScopes() throws Exception {
        jdbc.update("update farm_memberships set scopes = array['water'] where farm_id = ? and user_id = ?",
                farm.getId(), operator);
        assertEquals(403, send(get(url(farm, "/tanks")), operator, null));
        assertEquals(200, send(get(url(farm, "/pumps")), operator, null));

        jdbc.update("update farm_memberships set scopes = array['sensors'] where farm_id = ? and user_id = ?",
                farm.getId(), operator);
        assertEquals(200, send(get(url(farm, "/tanks")), operator, null));
        assertEquals(403, send(get(url(farm, "/pumps")), operator, null));
    }

    @Test
    void managerCreatesAndEdits() throws Exception {
        mvc.perform(post(url(farm, "/tanks")).contentType(MediaType.APPLICATION_JSON).content(TANK)
                        .with(jwt().jwt(j -> j.subject(manager.toString()))))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.id").exists());
        UUID id = jdbc.queryForObject("select id from tanks where farm_id = ?", UUID.class, farm.getId());
        assertEquals(200,
                send(patch(url(farm, "/tanks/" + id)), manager, "{\"name\":\"Upper\",\"capacityL\":6000}"));
        mvc.perform(get(url(farm, "/tanks")).with(jwt().jwt(j -> j.subject(manager.toString()))))
                .andExpect(jsonPath("$[0].name").value("Upper"))
                .andExpect(jsonPath("$[0].capacityL").value(6000))
                .andExpect(jsonPath("$[0].contents").value("water"));

        assertEquals(201,
                send(post(url(farm, "/cold-rooms")), manager, "{\"code\":\"C1\",\"name\":\"Milk\"}"));
        UUID room = jdbc.queryForObject("select id from cold_rooms where farm_id = ?", UUID.class, farm.getId());
        assertEquals(200,
                send(patch(url(farm, "/cold-rooms/" + room)), manager, "{\"name\":\"Meat\"}"));
        mvc.perform(get(url(farm, "/cold-rooms")).with(jwt().jwt(j -> j.subject(manager.toString()))))
                .andExpect(jsonPath("$[0].name").value("Meat"));
    }

    @Test
    void operatorReadsButCannotWrite() throws Exception {
        UUID id = tank(farm, "T9");
        for (String list : List.of("/tanks", "/cold-rooms", "/pumps"))
            assertEquals(200, send(get(url(farm, list)), operator, null), list);
        assertEquals(403, send(post(url(farm, "/tanks")), operator, TANK));
        assertEquals(403,
                send(patch(url(farm, "/tanks/" + id)), operator, "{\"name\":\"x\"}"));
        assertEquals(403,
                send(post(url(farm, "/cold-rooms")), operator, "{\"code\":\"C1\",\"name\":\"x\"}"));
    }

    @Test
    void foreignFarmRefused() throws Exception {
        UUID other = tank(farm2, "T1");
        assertEquals(403,
                send(patch(url(farm, "/tanks/" + other)), manager, "{\"name\":\"x\"}"));
        assertEquals(403, send(get(url(farm2, "/tanks")), manager, null));
    }

    @Test
    void duplicateCodeIs409() throws Exception {
        tank(farm, "T1");
        assertEquals(409, send(post(url(farm, "/tanks")), manager, TANK));
    }

    @Test
    void badContentsAndBlankNameAre400() throws Exception {
        assertEquals(400,
                send(post(url(farm, "/tanks")), manager, "{\"code\":\"T1\",\"name\":\"A\",\"contents\":\"milk\"}"));
        assertEquals(400,
                send(post(url(farm, "/tanks")), manager, "{\"code\":\"T1\",\"name\":\" \",\"contents\":\"water\"}"));
        assertEquals(400,
                send(post(url(farm, "/tanks")), manager,
                        "{\"code\":\"T1\",\"name\":\"A\",\"contents\":\"water\",\"capacityL\":-1}"));
    }

    @Test
    void patchCannotChangeContents() throws Exception {
        UUID id = tank(farm, "T1");
        assertEquals(200,
                send(patch(url(farm, "/tanks/" + id)), manager, "{\"name\":\"A\",\"contents\":\"fuel\"}"));
        assertEquals("water",
                jdbc.queryForObject("select contents from tanks where id = ?", String.class, id));
    }

    @Test
    void pumpsListedPerFarm() throws Exception {
        jdbc.update("insert into pumps(farm_id, code, name) values (?, 'P1', 'Well')", farm.getId());
        jdbc.update("insert into pumps(farm_id, code, name) values (?, 'P2', 'Other')", farm2.getId());
        mvc.perform(get(url(farm, "/pumps")).with(jwt().jwt(j -> j.subject(manager.toString()))))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].name").value("Well"));
    }
}
