package com.bumi.agropastura.water;

import com.bumi.agropastura.gis.dto.GisDtos.WaterSourceDto;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.IdempotencyService;
import com.bumi.agropastura.setup.SetupDtos.WaterNetworkDto;
import com.bumi.agropastura.water.WaterNetworkDtos.*;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/**
 * Unified Water-Network Model REST API: /api/v1/farms/{farmId}/water-network/...
 * Advisory only: zero pump/valve/actuator control routes.
 */
@RestController
@RequestMapping("/api/v1/farms/{farmId}/water-network")
@RequiredArgsConstructor
public class WaterNetworkController {

    private final WaterNetworkUnifiedService service;
    private final FarmAccessGuard guard;
    private final IdempotencyService idempotency;

    @GetMapping
    public WaterNetworkDto network(Authentication auth, @PathVariable UUID farmId) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireAnyScope(user, farmId, Role.FIELD_OPERATOR, "water", "map");
        return service.network(farmId);
    }

    @GetMapping("/validate")
    public WaterNetworkValidationDto validate(Authentication auth, @PathVariable UUID farmId) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireScope(user, farmId, Role.FIELD_OPERATOR, "water");
        guard.requireScope(user, farmId, Role.FIELD_OPERATOR, "map");
        return service.validate(farmId);
    }

    // ------------------------------------------------------------------ water sources

    @PostMapping("/sources")
    @ResponseStatus(HttpStatus.CREATED)
    public WaterSourceDto createSource(Authentication auth, @PathVariable UUID farmId,
                                       @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                       @Valid @RequestBody WaterSourceWriteRequest req) {
        UUID user = requireWrite(auth, farmId);
        return idempotency.executeAtomic(farmId, user, "POST /water-network/sources", key, req, 201,
                () -> service.createWaterSource(farmId, req, user), WaterSourceDto.class);
    }

    @PutMapping("/sources/{sourceId}")
    public WaterSourceDto updateSource(Authentication auth, @PathVariable UUID farmId,
                                       @PathVariable UUID sourceId,
                                       @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                       @Valid @RequestBody WaterSourceWriteRequest req) {
        UUID user = requireWrite(auth, farmId);
        return idempotency.executeAtomic(farmId, user, "PUT /water-network/sources/" + sourceId, key, req, 200,
                () -> service.updateWaterSource(farmId, sourceId, req, user), WaterSourceDto.class);
    }

    @DeleteMapping("/sources/{sourceId}")
    public WaterDeleteResultDto deleteSource(Authentication auth, @PathVariable UUID farmId,
                                             @PathVariable UUID sourceId,
                                             @RequestParam(defaultValue = "false") boolean retire) {
        requireWrite(auth, farmId);
        return service.deleteOrRetireWaterSource(farmId, sourceId, retire);
    }

    // ------------------------------------------------------------------ nodes

    @PostMapping("/nodes")
    @ResponseStatus(HttpStatus.CREATED)
    public WaterNetworkNodeDto createNode(Authentication auth, @PathVariable UUID farmId,
                                          @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                          @Valid @RequestBody WaterNodeWriteRequest req) {
        UUID user = requireWrite(auth, farmId);
        return idempotency.executeAtomic(farmId, user, "POST /water-network/nodes", key, req, 201,
                () -> service.createNode(farmId, req, user), WaterNetworkNodeDto.class);
    }

    @PutMapping("/nodes/{nodeId}")
    public WaterNetworkNodeDto updateNode(Authentication auth, @PathVariable UUID farmId,
                                          @PathVariable UUID nodeId,
                                          @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                          @Valid @RequestBody WaterNodeWriteRequest req) {
        UUID user = requireWrite(auth, farmId);
        return idempotency.executeAtomic(farmId, user, "PUT /water-network/nodes/" + nodeId, key, req, 200,
                () -> service.updateNode(farmId, nodeId, req, user), WaterNetworkNodeDto.class);
    }

    @DeleteMapping("/nodes/{nodeId}")
    public WaterDeleteResultDto deleteNode(Authentication auth, @PathVariable UUID farmId,
                                           @PathVariable UUID nodeId,
                                           @RequestParam(defaultValue = "false") boolean retire) {
        requireWrite(auth, farmId);
        return service.deleteOrRetireNode(farmId, nodeId, retire);
    }

    // ------------------------------------------------------------------ edges

    @PostMapping("/edges")
    @ResponseStatus(HttpStatus.CREATED)
    public WaterNetworkEdgeDto createEdge(Authentication auth, @PathVariable UUID farmId,
                                          @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                          @Valid @RequestBody WaterEdgeWriteRequest req) {
        UUID user = requireWrite(auth, farmId);
        return idempotency.executeAtomic(farmId, user, "POST /water-network/edges", key, req, 201,
                () -> service.createEdge(farmId, req, user), WaterNetworkEdgeDto.class);
    }

    @PutMapping("/edges/{edgeId}")
    public WaterNetworkEdgeDto updateEdge(Authentication auth, @PathVariable UUID farmId,
                                          @PathVariable UUID edgeId,
                                          @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                          @Valid @RequestBody WaterEdgeWriteRequest req) {
        UUID user = requireWrite(auth, farmId);
        return idempotency.executeAtomic(farmId, user, "PUT /water-network/edges/" + edgeId, key, req, 200,
                () -> service.updateEdge(farmId, edgeId, req, user), WaterNetworkEdgeDto.class);
    }

    @DeleteMapping("/edges/{edgeId}")
    public WaterDeleteResultDto deleteEdge(Authentication auth, @PathVariable UUID farmId,
                                           @PathVariable UUID edgeId,
                                           @RequestParam(defaultValue = "false") boolean retire) {
        requireWrite(auth, farmId);
        return service.deleteOrRetireEdge(farmId, edgeId, retire);
    }

    // ------------------------------------------------------------------ zone links

    @PostMapping("/zone-links")
    @ResponseStatus(HttpStatus.CREATED)
    public WaterNetworkZoneLinkDto upsertZoneLink(Authentication auth, @PathVariable UUID farmId,
                                                  @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                                  @Valid @RequestBody WaterZoneLinkWriteRequest req) {
        UUID user = requireWrite(auth, farmId);
        return idempotency.executeAtomic(farmId, user, "POST /water-network/zone-links", key, req, 201,
                () -> service.upsertZoneLink(farmId, req), WaterNetworkZoneLinkDto.class);
    }

    @DeleteMapping("/zone-links/{linkId}")
    public WaterDeleteResultDto deleteZoneLink(Authentication auth, @PathVariable UUID farmId,
                                               @PathVariable UUID linkId) {
        requireWrite(auth, farmId);
        return service.deleteZoneLink(farmId, linkId);
    }

    private UUID requireWrite(Authentication auth, UUID farmId) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireScope(user, farmId, Role.SUPERVISOR, "water");
        guard.requireScope(user, farmId, Role.SUPERVISOR, "map");
        return user;
    }
}
