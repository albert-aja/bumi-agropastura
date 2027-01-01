package com.bumi.agropastura.livestock.parasite;

import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.livestock.parasite.ParasiteControlDtos.CueEventDto;
import com.bumi.agropastura.livestock.parasite.ParasiteControlDtos.CueEventRequest;
import com.bumi.agropastura.livestock.parasite.ParasiteControlDtos.CueListDto;
import com.bumi.agropastura.livestock.parasite.ParasiteControlDtos.ScheduleRequest;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.IdempotencyService;
import com.bumi.agropastura.service.ModuleConfigService;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ParasiteControlControllerTest {

    private final UUID userId = UUID.randomUUID();
    private final UUID farmId = UUID.randomUUID();
    private final UUID orgId = UUID.randomUUID();
    private final UUID groupId = UUID.randomUUID();

    private Authentication auth() {
        Authentication auth = mock(Authentication.class);
        Jwt jwt = mock(Jwt.class);
        when(jwt.getSubject()).thenReturn(userId.toString());
        when(auth.getPrincipal()).thenReturn(jwt);
        return auth;
    }

    @Test
    void expiredVetOrMissingScopeFailsClosedWithAccessDenied() {
        FarmAccessGuard guard = mock(FarmAccessGuard.class);
        FarmMapper farms = mock(FarmMapper.class);
        ModuleConfigService modules = mock(ModuleConfigService.class);
        ParasiteControlService service = mock(ParasiteControlService.class);
        IdempotencyService idempotency = mock(IdempotencyService.class);
        when(guard.requireRoleOrSpecialist(userId, farmId, Role.FIELD_OPERATOR, Set.of(Role.VET), "livestock"))
                .thenThrow(new AccessDeniedException("access denied"));

        ParasiteControlController controller = new ParasiteControlController(guard, farms, modules, service, idempotency);

        assertThatThrownBy(() -> controller.listCues(auth(), farmId))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void activeVetWithLivestockScopeCanListAndDefer() {
        FarmAccessGuard guard = mock(FarmAccessGuard.class);
        FarmMapper farms = mock(FarmMapper.class);
        ModuleConfigService modules = mock(ModuleConfigService.class);
        ParasiteControlService service = mock(ParasiteControlService.class);
        IdempotencyService idempotency = mock(IdempotencyService.class);

        Farm farm = new Farm();
        farm.setId(farmId);
        farm.setOrganizationId(orgId);
        when(farms.selectById(farmId)).thenReturn(farm);
        when(guard.requireRoleOrSpecialist(eq(userId), eq(farmId), any(Role.class), eq(Set.of(Role.VET)), eq("livestock")))
                .thenReturn(Role.VET);
        when(service.evaluate(farmId)).thenReturn(new CueListDto(LocalDate.of(2027, 1, 1), "Asia/Jakarta", List.of()));

        CueEventRequest req = new CueEventRequest(UUID.randomUUID(), groupId, "key", LocalDate.of(2027, 1, 10), "waiting for lab");
        CueEventDto expected = new CueEventDto(req.id(), groupId, "key", "defer", req.deferUntil(), req.reason(), userId, OffsetDateTime.now());
        when(idempotency.executeAtomic(eq(farmId), eq(userId), any(), any(), eq(req), eq(201), any(), eq(CueEventDto.class)))
                .thenReturn(expected);

        ParasiteControlController controller = new ParasiteControlController(guard, farms, modules, service, idempotency);

        assertThat(controller.listCues(auth(), farmId).timezone()).isEqualTo("Asia/Jakarta");
        assertThat(controller.defer(auth(), farmId, "idem-1", req)).isEqualTo(expected);
    }

    @Test
    void fieldOperatorCannotSaveSchedule() {
        FarmAccessGuard guard = mock(FarmAccessGuard.class);
        FarmMapper farms = mock(FarmMapper.class);
        ModuleConfigService modules = mock(ModuleConfigService.class);
        ParasiteControlService service = mock(ParasiteControlService.class);
        IdempotencyService idempotency = mock(IdempotencyService.class);

        when(guard.requireRoleOrSpecialist(userId, farmId, Role.MANAGER, Set.of(Role.VET), "livestock"))
                .thenThrow(new AccessDeniedException("access denied"));

        ParasiteControlController controller = new ParasiteControlController(guard, farms, modules, service, idempotency);
        ScheduleRequest req = new ScheduleRequest(
                UUID.randomUUID(), groupId, true, 60, 7, "routine",
                true, 7, true, 11, 1, 3, 31, "Wet season");

        assertThatThrownBy(() -> controller.saveSchedule(auth(), farmId, "idem-2", req))
                .isInstanceOf(AccessDeniedException.class);
    }
}
