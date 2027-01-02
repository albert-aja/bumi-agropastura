package com.bumi.agropastura.reference;

import com.bumi.agropastura.reference.ReferenceDtos.DeviceTypeDto;
import com.bumi.agropastura.reference.ReferenceDtos.ReferenceListsDto;
import com.bumi.agropastura.reference.ReferenceDtos.UomDefinitionDto;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.FarmScope;
import com.bumi.agropastura.security.Role;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ReferenceServiceTest {

    private static final UUID FARM = UUID.fromString("c0000000-0000-0000-0000-000000000001");
    private static final UUID USER = UUID.fromString("b0000000-0000-0000-0000-000000000004");

    @Test
    void getReferenceLists_returnsSortedUomsDeviceTypesCategoriesRolesAndScopes() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.query(contains("from uom_definitions"), any(RowMapper.class))).thenReturn(List.of(
                new UomDefinitionDto("kg", "Kilogram", "mass", "kg", BigDecimal.ONE),
                new UomDefinitionDto("L", "Litre", "volume", "L", BigDecimal.ONE)
        ));
        when(jdbc.query(contains("from device_types"), any(RowMapper.class))).thenReturn(List.of(
                new DeviceTypeDto("ANIMAL_COLLAR", "Animal GPS collar", true),
                new DeviceTypeDto("WEATHER_STATION", "Weather station", false)
        ));

        ReferenceService service = new ReferenceService(jdbc);
        ReferenceListsDto dto = service.getReferenceLists();

        assertEquals(2, dto.uoms().size());
        assertEquals("kg", dto.uoms().get(0).code());
        assertEquals(2, dto.deviceTypes().size());
        assertTrue(dto.deviceTypes().get(0).isTracker());
        assertFalse(dto.deviceTypes().get(1).isTracker());
        assertFalse(dto.stockCategories().isEmpty());
        assertEquals(List.of("vet", "agronomist", "field_operator", "supervisor", "manager", "owner"), dto.roles());
        assertEquals(FarmScope.ORDERED_TOKENS, dto.scopes());
        assertEquals(13, dto.scopes().size());
    }

    @Test
    void controller_allowsFieldOperatorAndDeniesNonMember() {
        FarmAccessGuard guard = mock(FarmAccessGuard.class);
        ReferenceService references = mock(ReferenceService.class);
        ReferenceController controller = new ReferenceController(guard, references);

        Authentication auth = mock(Authentication.class);
        Jwt jwt = mock(Jwt.class);
        when(auth.getPrincipal()).thenReturn(jwt);
        when(jwt.getSubject()).thenReturn(USER.toString());

        ReferenceListsDto sample = new ReferenceListsDto(List.of(), List.of(), List.of(), List.of(), List.of());
        when(references.getReferenceLists()).thenReturn(sample);
        assertSame(sample, controller.getReferenceLists(auth, FARM));
        verify(guard).require(USER, FARM, Role.FIELD_OPERATOR);

        doThrow(new AccessDeniedException("access denied")).when(guard).require(USER, FARM, Role.FIELD_OPERATOR);
        assertThrows(AccessDeniedException.class, () -> controller.getReferenceLists(auth, FARM));
    }
}
