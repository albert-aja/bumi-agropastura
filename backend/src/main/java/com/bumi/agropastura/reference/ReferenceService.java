package com.bumi.agropastura.reference;

import com.bumi.agropastura.inventory.InventoryService;
import com.bumi.agropastura.reference.ReferenceDtos.DeviceTypeDto;
import com.bumi.agropastura.reference.ReferenceDtos.ReferenceListsDto;
import com.bumi.agropastura.reference.ReferenceDtos.UomDefinitionDto;
import com.bumi.agropastura.security.FarmScope;
import com.bumi.agropastura.security.Role;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/** Reads canonical reference metadata directly from PostgreSQL and Java enums (no duplication). */
@Service
@RequiredArgsConstructor
public class ReferenceService {

    /** GPS tracker device types that store coordinates in device_positions (migration 030). */
    public static final Set<String> TRACKER_CODES = Set.of("ANIMAL_COLLAR", "TRACTOR_TRACKER");

    private final JdbcTemplate jdbc;

    public ReferenceListsDto getReferenceLists() {
        List<UomDefinitionDto> uoms = jdbc.query(
                "select code, name, dimension, base_uom_code, to_base_factor from uom_definitions order by dimension, code",
                (rs, i) -> new UomDefinitionDto(
                        rs.getString("code"),
                        rs.getString("name"),
                        rs.getString("dimension"),
                        rs.getString("base_uom_code"),
                        rs.getBigDecimal("to_base_factor")));

        List<DeviceTypeDto> deviceTypes = jdbc.query(
                "select code, name from device_types order by code",
                (rs, i) -> {
                    String code = rs.getString("code");
                    return new DeviceTypeDto(code, rs.getString("name"), TRACKER_CODES.contains(code));
                });

        List<String> stockCategories = InventoryService.CATEGORIES.stream().sorted().toList();

        List<String> roles = Arrays.stream(Role.values())
                .sorted(Comparator.comparingInt(Role::rank))
                .map(Role::db)
                .toList();

        List<String> scopes = FarmScope.ORDERED_TOKENS;

        return new ReferenceListsDto(uoms, deviceTypes, stockCategories, roles, scopes);
    }
}
