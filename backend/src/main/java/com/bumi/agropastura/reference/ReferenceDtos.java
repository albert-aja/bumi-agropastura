package com.bumi.agropastura.reference;

import java.math.BigDecimal;
import java.util.List;

/** DTOs for farm-scoped reference lists (UOMs, device types, stock categories, roles, scopes). */
public final class ReferenceDtos {

    private ReferenceDtos() {}

    public record UomDefinitionDto(
            String code,
            String name,
            String dimension,
            String baseUnitCode,
            BigDecimal toBaseFactor
    ) {}

    public record DeviceTypeDto(
            String code,
            String name,
            boolean isTracker
    ) {}

    public record ReferenceListsDto(
            List<UomDefinitionDto> uoms,
            List<DeviceTypeDto> deviceTypes,
            List<String> stockCategories,
            List<String> roles,
            List<String> scopes
    ) {}
}
