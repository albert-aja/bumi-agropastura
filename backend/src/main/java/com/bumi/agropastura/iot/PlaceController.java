package com.bumi.agropastura.iot;

import com.bumi.agropastura.dto.ApiDtos.IdDto;
import com.bumi.agropastura.dto.PlaceDtos.*;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.service.ModuleConfigService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/** Places sensors can be attached to. Pumps are read only: no command or control endpoint exists here. */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class PlaceController {

    private static final String WATER_IOT = "water_iot";

    private final FarmAccessGuard guard;
    private final FarmMapper farms;
    private final ModuleConfigService modules;
    private final PlaceService places;

    @GetMapping("/farms/{farmId}/tanks")
    public List<TankDto> tanks(Authentication auth, @PathVariable UUID farmId) {
        require(auth, farmId, Role.FIELD_OPERATOR, "sensors");
        return places.tanks(farmId);
    }

    @PostMapping("/farms/{farmId}/tanks")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto createTank(Authentication auth, @PathVariable UUID farmId, @Valid @RequestBody TankCreateRequest r) {
        require(auth, farmId, Role.MANAGER, "sensors");
        return new IdDto(places.createTank(farmId, r));
    }

    @PatchMapping("/farms/{farmId}/tanks/{id}")
    public void updateTank(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
                           @Valid @RequestBody TankUpdateRequest r) {
        require(auth, farmId, Role.MANAGER, "sensors");
        places.updateTank(farmId, id, r);
    }

    @GetMapping("/farms/{farmId}/cold-rooms")
    public List<ColdRoomDto> coldRooms(Authentication auth, @PathVariable UUID farmId) {
        require(auth, farmId, Role.FIELD_OPERATOR, "sensors");
        return places.coldRooms(farmId);
    }

    @PostMapping("/farms/{farmId}/cold-rooms")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto createColdRoom(Authentication auth, @PathVariable UUID farmId,
                                @Valid @RequestBody ColdRoomCreateRequest r) {
        require(auth, farmId, Role.MANAGER, "sensors");
        return new IdDto(places.createColdRoom(farmId, r));
    }

    @PatchMapping("/farms/{farmId}/cold-rooms/{id}")
    public void updateColdRoom(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
                               @Valid @RequestBody ColdRoomUpdateRequest r) {
        require(auth, farmId, Role.MANAGER, "sensors");
        places.updateColdRoom(farmId, id, r);
    }

    @GetMapping("/farms/{farmId}/pumps")
    public List<PumpDto> pumps(Authentication auth, @PathVariable UUID farmId) {
        require(auth, farmId, Role.FIELD_OPERATOR, "water");
        return places.pumps(farmId);
    }

    private void require(Authentication auth, UUID farmId, Role role, String scope) {
        guard.requireScope(FarmAccessGuard.userId(auth), farmId, role, scope);
        Farm farm = farms.selectById(farmId);
        if (farm == null) throw new AccessDeniedException("access denied");
        modules.requireEnabled(farm.getOrganizationId(), WATER_IOT);
    }
}
