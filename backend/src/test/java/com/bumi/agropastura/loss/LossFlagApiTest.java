package com.bumi.agropastura.loss;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** One review per write path, with counts changing as before. The harvest path is in {@code HarvestReviewTest}. */
class LossFlagApiTest extends LossApiSupport {


    @Test
    void fieldCattleDeathIsFlagged() throws Exception {
        rule("cattle_death", 1, null);
        String herd = group("cattle", 10);
        death(herd, 2);
        assertEquals(1, reviews(herd));
        assertEquals(8, heads(herd));
    }

    @Test
    void webCattleDeathIsFlagged() throws Exception {
        rule("cattle_death", 1, null);
        String herd = group("cattle", 10);
        webDeath(herd, 2, TODAY);
        assertEquals(1, reviews(herd));
        assertEquals(8, heads(herd));
    }

    @Test
    void pondMortalityIsFlaggedOnceForARepeatedId() throws Exception {
        rule("pond_mortality", null, 5);
        String cohort = cohort();
        String id = UUID.randomUUID().toString();
        String at = now();
        assertEquals(id, pondDeath(cohort, at, "'weightKg':6,'id':'" + id + "'"));
        assertEquals(id, pondDeath(cohort, at, "'weightKg':6,'id':'" + id + "'"));
        assertEquals(1, reviews(cohort));
        assertEquals(1, jdbc.queryForObject("select count(*) from aqua_cohort_events where cohort_id = ?::uuid"
                + " and event_type = 'mortality'", Integer.class, cohort));
    }

    @Test
    void correctionOfFlaggedDeathIsJudgedAgain() throws Exception {
        rule("pond_mortality", 100, null);
        String cohort = cohort();
        String first = pondDeath(cohort, now(), "'countQty':150");
        // the corrected entry no longer counts: 40 is below the limit, 40 + 70 reaches it
        pondDeath(cohort, now(), "'countQty':40,'correctsEventId':'" + first + "'");
        assertEquals(1, reviews(cohort));
        pondDeath(cohort, now(), "'countQty':70");
        assertEquals(3, reviews(cohort));
    }

    @Test
    void coldSpoilageIsFlagged() throws Exception {
        rule("cold_spoilage", null, 10);
        String lot = lot();
        send(OPERATOR, COLD + "/lots/" + lot + "/movements", spoilage(-12, ",'reason':'power cut'"))
                .andExpect(status().isCreated());
        assertEquals(1, reviews(lot));
    }

    @Test
    void spoilageNeedsReason() throws Exception {
        String url = COLD + "/lots/" + lot() + "/movements";
        send(OPERATOR, url, spoilage(-12, "")).andExpect(status().isBadRequest());
        send(OPERATOR, url, spoilage(12, ",'reason':'power cut'")).andExpect(status().isBadRequest());
    }
}
