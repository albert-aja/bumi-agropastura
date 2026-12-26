package com.bumi.agropastura.fire;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@TestPropertySource(properties = "bumi.fire.firms.map-key=MAPKEY-SECRET-123")
class FireApiTest extends FireTestBase {

    @Autowired HotspotSyncService hotspots;

    private ResultActions get(UUID farmId, String path, UUID user) throws Exception {
        return mvc.perform(MockMvcRequestBuilders.get("/api/v1/farms/" + farmId + "/fire" + path).with(jwt().jwt(j -> j.subject(user.toString()))));
    }

    private void patrolWithStop(UUID user, UUID patrol, UUID stop) throws Exception {
        String base = "/api/v1/farms/" + farm.getId() + "/fire/patrols";
        mvc.perform(post(base).with(jwt().jwt(j -> j.subject(user.toString())))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"id\":\"" + patrol + "\",\"startedAt\":\"2026-09-10T01:00:00Z\"}"))
                .andExpect(status().isNoContent());
        mvc.perform(post(base + "/" + patrol + "/stops").with(jwt().jwt(j -> j.subject(user.toString())))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"id\":\"" + stop + "\",\"at\":\"2026-09-10T01:05:00Z\",\"answers\":{\"dry_fuel\":true},"
                        + "\"note\":\"grass\",\"photoCount\":0}"))
                .andExpect(status().isNoContent());
    }

    @Test
    void summaryShape() throws Exception {
        UUID op = user("field_operator");
        firms.bySource.put(SNPP, List.of(spot(SNPP, 4, "high", NOW.minusSeconds(3_600))));
        hotspots.sync(farm.getId());
        get(farm.getId(), "/summary", op).andExpect(status().isOk())
                .andExpect(jsonPath("$.level").value("unknown"))
                .andExpect(jsonPath("$.hasCoordinates").value(true))
                .andExpect(jsonPath("$.hotspotsConfigured").value(true))
                .andExpect(jsonPath("$.lastStatus").value("ok"))
                .andExpect(jsonPath("$.asOf").value("2026-09-09"))
                .andExpect(jsonPath("$.hotspots", hasSize(1)))
                .andExpect(jsonPath("$.hotspots[0].distanceKm").value(closeTo(4.0, 0.05)))
                .andExpect(jsonPath("$.hotspots[0].bearing").value("N"))
                .andExpect(jsonPath("$.fireWeather").value(nullValue()))
                .andExpect(content().string(not(containsString("MAPKEY-SECRET-123"))));
    }

    @Test
    void summaryIncludesFireWeatherHistoryInChronologicalOrder() throws Exception {
        UUID op = user("field_operator");
        jdbc.update("""
                insert into fire_weather_days
                    (farm_id, weather_date, temp_c, rh_pct, wind_kmh, rain_24_mm,
                     ffmc, dmc, dc, isi, bui, fwi, chain_start)
                values (?, '2026-09-08', 30.0, 60.0, 10.0, 0.0, 86.0, 8.0, 18.0, 6.0, 8.0, 9.1, '2026-09-01'),
                       (?, '2026-09-09', 31.5, 52.0, 14.0, 0.0, 88.2, 10.5, 22.1, 8.3, 10.5, 11.4, '2026-09-01')""",
                farm.getId(), farm.getId());
        get(farm.getId(), "/summary", op).andExpect(status().isOk())
                .andExpect(jsonPath("$.fireWeather.date").value("2026-09-09"))
                .andExpect(jsonPath("$.fireWeather.fwi").value(closeTo(11.4, 0.01)))
                .andExpect(jsonPath("$.fireWeather.ffmc").value(closeTo(88.2, 0.01)))
                .andExpect(jsonPath("$.fireWeather.dc").value(closeTo(22.1, 0.01)))
                .andExpect(jsonPath("$.fireWeather.isi").value(closeTo(8.3, 0.01)))
                .andExpect(jsonPath("$.fireWeather.settling").value(true))
                .andExpect(jsonPath("$.fireWeather.history", hasSize(2)))
                .andExpect(jsonPath("$.fireWeather.history[0].date").value("2026-09-08"))
                .andExpect(jsonPath("$.fireWeather.history[1].date").value("2026-09-09"));
    }

    @Test
    void patrolListAndDetailShape() throws Exception {
        UUID op = user("field_operator"), patrol = UUID.randomUUID(), stop = UUID.randomUUID();
        patrolWithStop(op, patrol, stop);
        get(farm.getId(), "/patrols", op).andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(patrol.toString()))
                .andExpect(jsonPath("$[0].stopCount").value(1))
                .andExpect(jsonPath("$[0].smokeSeen").value(false));
        get(farm.getId(), "/patrols/" + patrol, op).andExpect(status().isOk())
                .andExpect(jsonPath("$.patrol.id").value(patrol.toString()))
                .andExpect(jsonPath("$.stops[0].id").value(stop.toString()))
                .andExpect(jsonPath("$.stops[0].lat").value(nullValue()))
                .andExpect(jsonPath("$.stops[0].answers.dry_fuel").value(true))
                .andExpect(jsonPath("$.stops[0].note").value("grass"))
                .andExpect(jsonPath("$.stops[0].photos", hasSize(0)));
    }

    @Test
    void foreignFarmIsForbidden() throws Exception {
        UUID op = user("manager");
        get(foreign.getId(), "/summary", op).andExpect(status().isForbidden());
        get(foreign.getId(), "/patrols", op).andExpect(status().isForbidden());
    }

    @Test
    void moduleOffIsForbidden() throws Exception {
        UUID op = user("field_operator");
        jdbc.update("update org_module_configs set enabled = false where organization_id = ? and module_key = ?",
                org.getId(), "field_ops");
        get(farm.getId(), "/summary", op).andExpect(status().isForbidden());
    }

}
