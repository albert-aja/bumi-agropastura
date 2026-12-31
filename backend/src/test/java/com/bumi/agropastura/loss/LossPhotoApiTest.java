package com.bumi.agropastura.loss;

import com.bumi.agropastura.TestPhotos;
import com.bumi.agropastura.service.IdempotencyService;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.ResultActions;

import java.time.OffsetDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@TestPropertySource(properties = {
        "bumi.attachments.dir=target/test-attachments",
        "bumi.attachments.daily-max-count=0",
        "bumi.attachments.daily-max-bytes=0"
})
class LossPhotoApiTest extends LossApiSupport {

    static final String OTHER_FARM = "c0000000-0000-0000-0000-000000000002";
    static final byte[] PHOTO = TestPhotos.jpeg();

    @BeforeEach
    void enableCrop() {
        jdbc.update("update org_module_configs set enabled = true where organization_id = ?::uuid"
                + " and module_key = 'crop_plantation'", ORG);
    }

    @Test
    void cattleDeathPhotoUploads() throws Exception {
        upload(OPERATOR, "livestock_event", cattleDeath());
    }

    @Test
    void pondMortalityPhotoUploads() throws Exception {
        upload(OPERATOR, "aqua_event", pondDeath(cohort(), now(), "'countQty':5"));
    }

    @Test
    void coldSpoilagePhotoUploads() throws Exception {
        upload(OPERATOR, "cold_movement", coldSpoilage());
    }

    @Test
    void harvestWriteOffPhotoIsForSupervisors() throws Exception {
        String id = upload(SUPERVISOR, "harvest_write_off", writeOff());
        content(SUPERVISOR, id).andExpect(status().isOk());
        content(OPERATOR, id).andExpect(status().isForbidden());
        init(OPERATOR, FARM, "harvest_write_off", writeOff(), UUID.randomUUID()).andExpect(status().isForbidden());
    }

    @Test
    void otherFarmIsRefused() throws Exception {
        String record = cattleDeath();
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?::uuid, ?::uuid,"
                + " 'field_operator', array['all'])", OTHER_FARM, OPERATOR);
        init(OPERATOR, OTHER_FARM, "livestock_event", record, UUID.randomUUID()).andExpect(status().isForbidden());
        assertEquals(0, photos(record));
    }

    @Test
    void recordNotYetSyncedIsRefusedAndNothingStored() throws Exception {
        for (String type : new String[]{"livestock_event", "aqua_event", "harvest_write_off", "cold_movement"}) {
            String missing = UUID.randomUUID().toString();
            init(SUPERVISOR, FARM, type, missing, UUID.randomUUID()).andExpect(status().isForbidden());
            assertEquals(0, photos(missing));
        }
    }

    @Test
    void sixthPhotoIsRefusedButARetryIsNot() throws Exception {
        String record = cattleDeath();
        for (int i = 0; i < 4; i++) {
            init(OPERATOR, FARM, "livestock_event", record, UUID.randomUUID()).andExpect(status().isOk());
        }
        UUID fifth = UUID.randomUUID();
        init(OPERATOR, FARM, "livestock_event", record, fifth).andExpect(status().isOk());
        init(OPERATOR, FARM, "livestock_event", record, fifth).andExpect(status().isOk());
        init(OPERATOR, FARM, "livestock_event", record, UUID.randomUUID()).andExpect(status().isConflict());
        assertEquals(5, photos(record));
    }

    @Test
    void aquacultureScopeIsRequiredAndEnough() throws Exception {
        String record = pondDeath(cohort(), now(), "'countQty':5");
        scopes("crop");
        init(OPERATOR, FARM, "aqua_event", record, UUID.randomUUID()).andExpect(status().isForbidden());
        assertEquals(0, photos(record));
        // no field_ops scope is needed: the source record decides
        scopes("aquaculture");
        String id = upload(OPERATOR, "aqua_event", record);
        content(OPERATOR, id).andExpect(status().isOk());
        scopes("crop");
        content(OPERATOR, id).andExpect(status().isForbidden());
    }

    @Test
    void chunkAndCompleteNeedTheSourceScope() throws Exception {
        String record = cattleDeath();
        String id = idFrom(init(OPERATOR, FARM, "livestock_event", record, UUID.randomUUID()));
        scopes("field_ops");
        chunk(OPERATOR, id).andExpect(status().isForbidden());
        send(OPERATOR, FARM_API + "/attachments/" + id + "/complete", "").andExpect(status().isForbidden());
    }

    void scopes(String scope) {
        jdbc.update("update farm_memberships set scopes = array[?] where user_id = ?::uuid", scope, OPERATOR);
    }

    String cattleDeath() throws Exception {
        UUID id = UUID.randomUUID();
        death(group("cattle", 10), id, 1, OffsetDateTime.now().minusSeconds(5));
        return id.toString();
    }

    String coldSpoilage() throws Exception {
        return idOf(send(OPERATOR, COLD + "/lots/" + lot() + "/movements", spoilage(-12, ",'reason':'power cut'")));
    }

    String writeOff() {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into harvest_write_offs (id, farm_id, zone_id, bunches, reason, recorded_by) select"
                + " ?, farm_id, id, 3, 'rotten', ?::uuid from zones where farm_id = ?::uuid limit 1",
                id, SUPERVISOR, FARM);
        return id.toString();
    }

    int photos(String record) {
        return jdbc.queryForObject("select count(*) from attachments where subject_id = ?::uuid", Integer.class,
                record);
    }

    ResultActions init(String user, String farm, String type, String record, UUID clientId) throws Exception {
        return send(user, "/api/v1/farms/" + farm + "/attachments/init",
                ("{'clientId':'%s','subjectType':'%s','subjectId':'%s','fileName':'a.jpg','contentType':'image/jpeg',"
                        + "'byteSize':%d,'sha256':'%s'}").formatted(clientId, type, record, PHOTO.length,
                        IdempotencyService.sha256Hex(PHOTO)));
    }

    static String idFrom(ResultActions r) throws Exception {
        r.andExpect(status().isOk());
        return JsonPath.read(r.andReturn().getResponse().getContentAsString(), "$.id");
    }

    ResultActions chunk(String user, String id) throws Exception {
        return mvc.perform(put(FARM_API + "/attachments/" + id + "/chunks").param("offset", "0")
                .with(jwt().jwt(j -> j.subject(user)))
                .contentType(MediaType.APPLICATION_OCTET_STREAM).content(PHOTO));
    }

    String upload(String user, String type, String record) throws Exception {
        String id = idFrom(init(user, FARM, type, record, UUID.randomUUID()));
        chunk(user, id).andExpect(status().isOk());
        send(user, FARM_API + "/attachments/" + id + "/complete", "").andExpect(status().isOk());
        assertEquals(1, photos(record));
        return id;
    }

    ResultActions content(String user, String id) throws Exception {
        return mvc.perform(get(FARM_API + "/attachments/" + id + "/content").with(jwt().jwt(j -> j.subject(user))));
    }
}
