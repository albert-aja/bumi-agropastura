package com.bumi.agropastura.loss;

import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** When a rule applies, and which entries of a day it marks. */
class LossReviewServiceTest extends LossApiSupport {

    @Test
    void offRuleFlagsNothing() throws Exception {
        String herd = group("cattle", 10);
        death(herd, 5);
        assertEquals(0, reviews(herd));
    }

    @Test
    void daySumReachingLimitFlagsAllOfThatDay() throws Exception {
        rule("cattle_death", 3, null);
        String herd = group("buffalo", 10);
        death(herd, 1);
        webDeath(herd, 1, TODAY);
        assertEquals(0, reviews(herd));
        death(herd, 1);
        assertEquals(3, reviews(herd));
    }

    @Test
    void otherHerdAndOtherDayDoNotCount() throws Exception {
        rule("cattle_death", 2, null);
        String herd = group("cattle", 10);
        String other = group("cattle", 10);
        death(herd, 1);
        death(other, 1);
        webDeath(herd, 1, TODAY.minusDays(1));
        assertEquals(0, reviews(herd));
        assertEquals(0, reviews(other));
    }

    @Test
    void goatDeathIsNotFlagged() throws Exception {
        rule("cattle_death", 1, null);
        String herd = group("goat", 10);
        death(herd, 4);
        assertEquals(0, reviews(herd));
    }

    @Test
    void retryMakesOneReview() throws Exception {
        rule("cattle_death", 1, null);
        String herd = group("cattle", 10);
        UUID id = UUID.randomUUID();
        OffsetDateTime at = OffsetDateTime.now().minusSeconds(5);
        death(herd, id, 1, at);
        death(herd, id, 1, at);
        assertEquals(1, reviews(herd));
        assertEquals(9, heads(herd));
    }
}
