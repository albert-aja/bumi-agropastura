package com.bumi.agropastura.dashboard;

import com.bumi.agropastura.dashboard.RoleDashboardDtos.*;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

/** Farm-scoped role dashboards for Supervisor (no money), Manager, and Owner. */
@RestController
@RequestMapping("/api/v1/farms/{farmId}/dashboards")
@RequiredArgsConstructor
public class RoleDashboardController {

    private static final String[] SUPERVISOR_SCOPES = {"crop", "livestock", "inventory", "equipment", "field_ops", "water"};
    private static final String[] MANAGER_SCOPES = {"crop", "livestock", "inventory", "equipment", "field_ops", "commerce"};

    private final FarmAccessGuard guard;
    private final FarmMapper farms;
    private final RoleDashboardService dashboards;

    private static LocalDate farmToday(Farm farm) {
        String tz = (farm != null && farm.getTimezone() != null && !farm.getTimezone().isBlank())
                ? farm.getTimezone().trim()
                : "Asia/Jakarta";
        return LocalDate.now(ZoneId.of(tz));
    }

    @GetMapping("/supervisor")
    public SupervisorDashboardDto supervisor(
            Authentication auth, @PathVariable UUID farmId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireAnyScope(user, farmId, Role.SUPERVISOR, SUPERVISOR_SCOPES);
        Farm farm = farms.selectById(farmId);
        if (farm == null) throw new AccessDeniedException("access denied");
        LocalDate day = date != null ? date : farmToday(farm);
        return dashboards.supervisor(farmId, day);
    }

    @GetMapping("/manager")
    public ManagerDashboardDto manager(
            Authentication auth, @PathVariable UUID farmId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireAnyScope(user, farmId, Role.MANAGER, MANAGER_SCOPES);
        Farm farm = farms.selectById(farmId);
        if (farm == null) throw new AccessDeniedException("access denied");
        LocalDate end = to != null ? to : farmToday(farm);
        LocalDate start = from != null ? from : end.minusDays(29);
        return dashboards.manager(farmId, farm.getOrganizationId(), start, end);
    }

    /**
     * One read transaction for the guard and every farm: one connection, so the tenant context is set once instead of
     * around each of the many queries, which is what kept this page over the web client's timeout.
     */
    @GetMapping("/owner")
    @Transactional(readOnly = true)
    public OwnerDashboardDto owner(
            Authentication auth, @PathVariable UUID farmId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.require(user, farmId, Role.OWNER);
        Farm farm = farms.selectById(farmId);
        if (farm == null) throw new AccessDeniedException("access denied");
        List<Farm> orgFarms = guard.accessibleFarmsInSameOrganization(user, farmId);
        LocalDate end = to != null ? to : farmToday(farm);
        LocalDate start = from != null ? from : end.minusDays(29);
        return dashboards.owner(farm.getOrganizationId(), orgFarms, start, end);
    }
}
