package com.bumi.agropastura.profiles;

import com.bumi.agropastura.profiles.OrgProfileDtos.*;
import com.bumi.agropastura.service.ConflictException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class OrgProfileServiceTest {

    private static final UUID ORG_A = UUID.fromString("a0000000-0000-0000-0000-000000000001");
    private static final UUID ORG_B = UUID.fromString("a0000000-0000-0000-0000-000000000002");
    private static final UUID MANAGER = UUID.fromString("b0000000-0000-0000-0000-000000000002");
    private static final UUID OPERATOR = UUID.fromString("b0000000-0000-0000-0000-000000000004");
    private static final UUID PROF_GLOBAL = UUID.fromString("f0000000-0000-0000-0000-000000000001");
    private static final UUID PROF_ORG = UUID.fromString("f0000000-0000-0000-0000-000000000002");
    private static final UUID VER_NEW = UUID.fromString("f0000000-0000-0000-0000-000000000099");

    private static void stubManager(JdbcTemplate jdbc, UUID orgId, UUID userId) {
        when(jdbc.queryForList(contains("role in ('owner', 'manager')"), eq(orgId), eq(userId)))
                .thenReturn(List.of(Map.of("1", 1)));
    }

    @Test
    void invalidDomain_andNonManagerWrites_rejected() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        OrgProfileService service = new OrgProfileService(jdbc, new ObjectMapper());
        assertThrows(IllegalArgumentException.class, () -> service.list(MANAGER, ORG_A, "aquaculture"));

        when(jdbc.queryForList(contains("role in ('owner', 'manager')"), any(UUID.class), any(UUID.class)))
                .thenReturn(List.of());
        assertThrows(AccessDeniedException.class, () -> service.copy(OPERATOR, ORG_A, "soil", PROF_GLOBAL, null));
        assertThrows(AccessDeniedException.class, () -> service.publishVersion(MANAGER, ORG_B, "soil", PROF_ORG,
                new PublishProfileVersionRequest(Map.of(), null)));
    }

    @Test
    void publishVersion_rejectsGlobalProfileAndCrossOrg() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        stubManager(jdbc, ORG_A, MANAGER);
        when(jdbc.queryForList(contains("select organization_id from soil_profiles"), eq(PROF_GLOBAL)))
                .thenReturn(List.of(java.util.Collections.singletonMap("organization_id", null)));
        when(jdbc.queryForList(contains("select organization_id from soil_profiles"), eq(PROF_ORG)))
                .thenReturn(List.of(Map.of("organization_id", ORG_B)));

        OrgProfileService service = new OrgProfileService(jdbc, new ObjectMapper());
        Map<String, Object> validSoil = Map.of(
                "fieldCapacityMm", 180, "wiltingPointMm", 80,
                "maxDailyDrainageRateMm", 20, "readilyAvailableFraction", 0.5, "runoffFactor", 0.2);
        assertThrows(AccessDeniedException.class, () -> service.publishVersion(MANAGER, ORG_A, "soil", PROF_GLOBAL,
                new PublishProfileVersionRequest(validSoil, null)));
        assertThrows(AccessDeniedException.class, () -> service.publishVersion(MANAGER, ORG_A, "soil", PROF_ORG,
                new PublishProfileVersionRequest(validSoil, null)));
    }

    @Test
    void publishVersion_appendsNewVersionOnOrgProfile() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        stubManager(jdbc, ORG_A, MANAGER);
        when(jdbc.queryForList(contains("select organization_id from soil_profiles"), eq(PROF_ORG)))
                .thenReturn(List.of(Map.of("organization_id", ORG_A)));
        when(jdbc.queryForObject(contains("coalesce(max(version), 0)"), eq(Integer.class), eq(PROF_ORG)))
                .thenReturn(1);
        when(jdbc.queryForObject(contains("insert into soil_profile_versions"), eq(UUID.class),
                eq(PROF_ORG), eq(2), any(), any(), any(), any(), any(), eq("Verified")))
                .thenReturn(VER_NEW);

        OrgProfileService service = new OrgProfileService(jdbc, new ObjectMapper());
        OrgProfileVersionDto v = service.publishVersion(MANAGER, ORG_A, "soil", PROF_ORG,
                new PublishProfileVersionRequest(Map.of(
                        "fieldCapacityMm", 190, "wiltingPointMm", 85,
                        "maxDailyDrainageRateMm", 25, "readilyAvailableFraction", 0.55, "runoffFactor", 0.15),
                        "Verified"));
        assertEquals(2, v.versionNo());
        assertEquals(VER_NEW, v.versionId());
    }

    @Test
    void copy_rejectsDuplicateOrgCopyWith409() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        stubManager(jdbc, ORG_A, MANAGER);
        when(jdbc.queryForList(contains("select * from soil_profiles"), eq(PROF_GLOBAL)))
                .thenReturn(List.of(new java.util.HashMap<>(Map.of("code", "LOAM", "name", "Loam"))));
        when(jdbc.queryForObject(contains("insert into soil_profiles"), eq(UUID.class), eq(ORG_A), eq("LOAM"), eq("Loam")))
                .thenThrow(new DuplicateKeyException("ux_soil_profiles_code_org"));

        OrgProfileService service = new OrgProfileService(jdbc, new ObjectMapper());
        assertThrows(ConflictException.class, () -> service.copy(MANAGER, ORG_A, "soil", PROF_GLOBAL, null));
    }

    @Test
    void validateParams_enforcesSoilCropAndSpeciesInvariants() {
        // Soil: wilting >= field capacity
        assertThrows(IllegalArgumentException.class, () -> OrgProfileService.validateParams("soil", Map.of(
                "fieldCapacityMm", 80, "wiltingPointMm", 80,
                "maxDailyDrainageRateMm", 20, "readilyAvailableFraction", 0.5, "runoffFactor", 0.2)));
        // Crop: inverted ageBandRules
        assertThrows(IllegalArgumentException.class, () -> OrgProfileService.validateParams("crop", Map.of(
                "ageBandRules", Map.of(
                        "immature_max_years", 5, "young_mature_max_years", 4,
                        "prime_max_years", 18, "old_max_years", 24))));
        // Species: gestation out of range, weaningAgeDays out of range, & usesFeed=false with dmi_ration
        assertThrows(IllegalArgumentException.class, () -> OrgProfileService.validateParams("species", Map.of(
                "gestationDays", 500)));
        assertThrows(IllegalArgumentException.class, () -> OrgProfileService.validateParams("species", Map.of(
                "weaningAgeDays", 0)));
        assertThrows(IllegalArgumentException.class, () -> OrgProfileService.validateParams("species", Map.of(
                "weaningAgeDays", 1001)));
        assertThrows(IllegalArgumentException.class, () -> OrgProfileService.validateParams("species", Map.of(
                "usesFeed", false, "feedMode", "dmi_ration")));
        assertDoesNotThrow(() -> OrgProfileService.validateParams("species", Map.of(
                "gestationDays", 283, "oestrousCycleDays", 21, "weaningAgeDays", 90,
                "usesFeed", true, "feedMode", "dmi_ration")));
    }
}
