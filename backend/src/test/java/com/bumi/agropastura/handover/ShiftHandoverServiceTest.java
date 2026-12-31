package com.bumi.agropastura.handover;

import com.bumi.agropastura.handover.ShiftHandoverDtos.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.time.OffsetDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ShiftHandoverServiceTest {

    private static final UUID FARM = UUID.fromString("c0000000-0000-0000-0000-000000000001");
    private static final UUID USER = UUID.fromString("b0000000-0000-0000-0000-000000000004");
    private static final UUID ID = UUID.fromString("d0000000-0000-0000-0000-000000000099");

    @Test
    void create_validatesInputsAndStoresServerComputedSnapshot() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject(contains("anomaly_alerts"), eq(Integer.class), eq(FARM))).thenReturn(2);
        when(jdbc.queryForObject(contains("current_lvs_feeding_stock"), eq(Integer.class), eq(FARM))).thenReturn(1);
        when(jdbc.queryForObject(contains("current_aqua_feeding_stock"), eq(Integer.class), eq(FARM))).thenReturn(2);
        when(jdbc.queryForObject(contains("irrigation_plans"), eq(Integer.class), eq(FARM))).thenReturn(3);
        ShiftHandoverDto created = new ShiftHandoverDto(
                ID, FARM, "morning", "livestock", "Check pen B2 water",
                USER, null, OffsetDateTime.now(), 2, 3, 3);
        when(jdbc.queryForObject(contains("insert into shift_handovers"), any(RowMapper.class),
                eq(FARM), eq("morning"), eq("livestock"), eq("Check pen B2 water"), anyString(), eq(USER)))
                .thenReturn(created);

        ShiftHandoverService service = new ShiftHandoverService(jdbc, new ObjectMapper());
        ShiftHandoverDto res = service.create(FARM, USER,
                new CreateShiftHandoverRequest("Morning", "livestock", "  Check pen B2 water  "));
        assertEquals("morning", res.shiftLabel());
        assertEquals(2, res.openCriticalAlerts());
        assertEquals(3, res.unsettledFeedings());
        assertEquals(3, res.pendingIrrigationPlans());

        verify(jdbc).queryForObject(contains("ACKNOWLEDGED"), eq(Integer.class), eq(FARM));
        verify(jdbc).queryForObject(contains("pending_approval"), eq(Integer.class), eq(FARM));

        assertThrows(IllegalArgumentException.class, () -> service.create(FARM, USER,
                new CreateShiftHandoverRequest("midnight", "all", "x")));
        assertThrows(IllegalArgumentException.class, () -> service.create(FARM, USER,
                new CreateShiftHandoverRequest("morning", "bogus", "x")));
        assertThrows(IllegalArgumentException.class, () -> service.create(FARM, USER,
                new CreateShiftHandoverRequest("morning", "all", "   ")));
    }
}
