package com.bumi.agropastura.gis;

import com.bumi.agropastura.gis.dto.MapPackDto;
import com.bumi.agropastura.gis.service.MapPackService;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

/** The phone's offline base map: one pmtiles file per farm. */
@RestController
@RequestMapping("/api/v1/farms/{farmId}/map-pack")
@RequiredArgsConstructor
public class MapPackController {

    private final FarmAccessGuard guard;
    private final MapPackService packs;

    @GetMapping
    public MapPackDto info(Authentication auth, @PathVariable UUID farmId) {
        guard.require(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR);
        return packs.info(farmId);
    }

    @GetMapping("/{version}/content")
    public ResponseEntity<Resource> content(Authentication auth, @PathVariable UUID farmId,
                                            @PathVariable String version) {
        guard.require(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR);
        Resource file = packs.file(farmId, version)
                .map(FileSystemResource::new)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_OCTET_STREAM).body(file);
    }
}
