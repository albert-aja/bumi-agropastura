package com.bumi.agropastura.cropprotection;

import com.bumi.agropastura.cropprotection.CropProtectionDtos.CreateCropProtectionProductRequest;
import com.bumi.agropastura.cropprotection.CropProtectionDtos.CropProtectionProductDto;
import com.bumi.agropastura.security.FarmAccessGuard;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Org-scoped crop-protection product catalog and waiting-day lookup endpoints. */
@RestController
@RequestMapping("/api/v1/organizations/{organizationId}/crop-protection-products")
@RequiredArgsConstructor
public class CropProtectionController {

    private final CropProtectionCatalogService catalog;

    @GetMapping
    public List<CropProtectionProductDto> list(
            Authentication auth,
            @PathVariable UUID organizationId,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String cropCode,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf
    ) {
        return catalog.list(FarmAccessGuard.userId(auth), organizationId, q, cropCode, asOf);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CropProtectionProductDto create(
            Authentication auth,
            @PathVariable UUID organizationId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateCropProtectionProductRequest req
    ) {
        return catalog.createOrPublishVersion(FarmAccessGuard.userId(auth), organizationId, req);
    }
}
