package com.bumi.agropastura.livestock.vaccine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.bumi.agropastura.livestock.LivestockService;
import com.bumi.agropastura.livestock.vaccine.VaccinationDtos.DueRowDto;
import com.bumi.agropastura.livestock.vaccine.VaccinationDtos.VaccinationDemandForecastDto;
import com.bumi.agropastura.livestock.vaccine.VaccinationDtos.VaccinationDemandItemDto;
import com.bumi.agropastura.service.ConflictException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;

class VaccinationInvLinkUnitTest {

    @Test
    void stockStatusReflectsInventoryLinkAndShortfallWithoutBlocking() {
        UUID itemId = UUID.randomUUID();
        assertEquals("unlinked", VaccinationService.computeStockStatus(true, null, 5, 0));
        assertEquals("inventory_off", VaccinationService.computeStockStatus(false, itemId, 5, 0));
        assertEquals("posted", VaccinationService.computeStockStatus(true, itemId, 5, 5));
        assertEquals("short", VaccinationService.computeStockStatus(true, itemId, 5, 2));
    }

    @Test
    void demandForecastAggregatesDueRowsWithinHorizonAndComputesShortfall() {
        LocalDate asOf = LocalDate.of(2026, 3, 1);
        UUID pmkItem = UUID.randomUUID();
        UUID lsdItem = UUID.randomUUID();
        UUID herd = UUID.randomUUID();

        List<DueRowDto> rows = List.of(
                // Overdue tagged animal: 1 dose
                new DueRowDto("PMK", herd, "H1", UUID.randomUUID(), "T1", "first", asOf.minusDays(2), "OVERDUE", 0, 1, null, null),
                // Due in 10 days (untagged, 5 needed, 2 covered -> 3 doses)
                new DueRowDto("PMK", herd, "H1", null, null, "repeat", asOf.plusDays(10), "PARTLY_DONE", 2, 5, null, null),
                // Beyond 30 days -> excluded
                new DueRowDto("PMK", herd, "H1", UUID.randomUUID(), "T2", "repeat", asOf.plusDays(45), "DUE_SOON", 0, 1, null, null),
                // Postponed -> excluded
                new DueRowDto("LSD", herd, "H1", UUID.randomUUID(), "T3", "first", asOf.plusDays(5), "POSTPONED", 0, 1, null, asOf.plusDays(20)),
                // Up to date -> excluded
                new DueRowDto("LSD", herd, "H1", UUID.randomUUID(), "T4", "first", asOf.plusDays(5), "UP_TO_DATE", 1, 1, null, null),
                // LSD due in 7 days: 2 doses, unlinked stock -> null avail/shortfall
                new DueRowDto("LSD", herd, "H1", null, null, "first", asOf.plusDays(7), "DUE_SOON", 0, 2, null, null)
        );

        VaccinationDemandForecastDto forecast = VaccinationService.computeDemandForecast(
                asOf, 30, rows,
                Map.of("PMK", pmkItem),
                Map.of(pmkItem, new BigDecimal("3")));

        assertEquals(2, forecast.items().size());
        VaccinationDemandItemDto lsd = forecast.items().stream().filter(i -> i.disease().equals("LSD")).findFirst().orElseThrow();
        VaccinationDemandItemDto pmk = forecast.items().stream().filter(i -> i.disease().equals("PMK")).findFirst().orElseThrow();

        assertEquals(4, pmk.requiredDoses());
        assertEquals(new BigDecimal("3"), pmk.availableDoses());
        assertEquals(new BigDecimal("1"), pmk.shortfallDoses());

        assertEquals(2, lsd.requiredDoses());
        assertNull(lsd.availableDoses());
        assertNull(lsd.shortfallDoses());
    }

    @Test
    void linkMatingBirthValidatesFarmBirthEventAndSingleClose() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        LivestockService service = new LivestockService(jdbc, null, null, null, null, null, null, null, null, null, null, null);
        UUID farmId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID matingId = UUID.randomUUID();
        UUID birthEventId = UUID.randomUUID();

        // Missing mating -> AccessDeniedException
        when(jdbc.queryForList(anyString(), eq(matingId), eq(farmId))).thenReturn(List.of());
        assertThrows(AccessDeniedException.class,
                () -> service.linkMatingBirth(farmId, userId, matingId, birthEventId));

        // Mating exists, birth event invalid -> IllegalArgumentException
        when(jdbc.queryForList(anyString(), eq(matingId), eq(farmId))).thenReturn(List.of(Map.of("1", 1)));
        when(jdbc.queryForList(anyString(), eq(birthEventId), eq(farmId))).thenReturn(List.of());
        assertThrows(IllegalArgumentException.class,
                () -> service.linkMatingBirth(farmId, userId, matingId, birthEventId));

        // Already closed -> ConflictException
        when(jdbc.queryForList(anyString(), eq(birthEventId), eq(farmId))).thenReturn(List.of(Map.of("1", 1)));
        when(jdbc.queryForList(anyString(), eq(matingId))).thenReturn(List.of(Map.of("1", 1)));
        assertThrows(ConflictException.class,
                () -> service.linkMatingBirth(farmId, userId, matingId, birthEventId));
    }
}
