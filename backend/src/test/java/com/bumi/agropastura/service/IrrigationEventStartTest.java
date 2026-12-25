package com.bumi.agropastura.service;

import com.bumi.agropastura.dto.ApiDtos.IrrigationEventRequest;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.*;

class IrrigationEventStartTest {
    private static final ZoneId JAKARTA = ZoneId.of("Asia/Jakarta");

    private static IrrigationEventRequest event(String date, String local, String offset) {
        return new IrrigationEventRequest(null, null, null, LocalDate.parse(date),
                BigDecimal.TEN, null, "manual", "measured",
                offset == null ? null : OffsetDateTime.parse(offset), local == null ? null : LocalTime.parse(local));
    }

    @Test
    void farmLocalTimeCanFallOnThePreviousUtcDay() {
        var start = InputService.eventStart(event("2027-01-03", "00:15", null), JAKARTA);
        assertEquals(OffsetDateTime.parse("2027-01-03T00:15:00+07:00"), start);
    }

    @Test
    void absenceAndLegacyOffsetStillWork() {
        assertNull(InputService.eventStart(event("2027-01-03", null, null), JAKARTA));
        String offset = "2027-01-02T17:15:00Z";
        assertEquals(OffsetDateTime.parse(offset), InputService.eventStart(event("2027-01-03", null, offset), JAKARTA));
        assertThrows(IllegalArgumentException.class,
                () -> InputService.eventStart(event("2027-01-02", null, offset), JAKARTA));
        assertThrows(IllegalArgumentException.class,
                () -> InputService.eventStart(event("2027-01-03", "00:15", offset), JAKARTA));
    }

    @Test
    void rejectsNonexistentAndAmbiguousFarmLocalTimes() {
        var london = ZoneId.of("Europe/London");
        assertThrows(IllegalArgumentException.class,
                () -> InputService.eventStart(event("2027-03-28", "01:30", null), london));
        assertThrows(IllegalArgumentException.class,
                () -> InputService.eventStart(event("2027-10-31", "01:30", null), london));
    }

    @Test
    void absentStartTimeDoesNotChangeLegacyIdempotencyPayload() {
        var mapper = new ObjectMapper().findAndRegisterModules();
        assertFalse(mapper.valueToTree(event("2027-01-03", null, null)).has("startTime"));
        assertTrue(mapper.valueToTree(event("2027-01-03", "00:15", null)).has("startTime"));
    }
}
