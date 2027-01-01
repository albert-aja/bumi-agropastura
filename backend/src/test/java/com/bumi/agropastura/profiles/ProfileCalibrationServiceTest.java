package com.bumi.agropastura.profiles;

import com.bumi.agropastura.profiles.OrgProfileDtos.OrgProfileVersionDto;
import com.bumi.agropastura.profiles.ProfileCalibrationDtos.CalibrationDecisionRequest;
import com.bumi.agropastura.profiles.ProfileCalibrationDtos.CalibrationProposalDto;
import com.bumi.agropastura.profiles.ProfileCalibrationService.DivergenceEvaluation;
import com.bumi.agropastura.service.ConflictException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.access.AccessDeniedException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ProfileCalibrationServiceTest {

    private static final UUID ORG = UUID.fromString("a0000000-0000-0000-0000-000000000001");
    private static final UUID MANAGER = UUID.fromString("b0000000-0000-0000-0000-000000000002");
    private static final UUID OPERATOR = UUID.fromString("b0000000-0000-0000-0000-000000000004");
    private static final UUID PROFILE = UUID.fromString("c0000000-0000-0000-0000-000000000001");
    private static final UUID BASE_VER = UUID.fromString("c0000000-0000-0000-0000-000000000010");
    private static final UUID MINTED_VER = UUID.fromString("c0000000-0000-0000-0000-000000000011");
    private static final UUID PROPOSAL = UUID.fromString("d0000000-0000-0000-0000-000000000001");
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-01T00:00:00Z"), ZoneOffset.UTC);

    @Test
    void evaluateDivergence_suppressesInsufficientSamplesNullsAndBelowThreshold() {
        assertTrue(ProfileCalibrationService.evaluateDivergence(
                2, 3, new BigDecimal("1.5"), new BigDecimal("2.0"),
                new BigDecimal("10"), new BigDecimal("1.5"), "targetFcr", "ratio").isEmpty());
        assertTrue(ProfileCalibrationService.evaluateDivergence(
                5, 3, null, new BigDecimal("2.0"),
                new BigDecimal("10"), new BigDecimal("1.5"), "targetFcr", "ratio").isEmpty());
        assertTrue(ProfileCalibrationService.evaluateDivergence(
                5, 3, new BigDecimal("1.5"), null,
                new BigDecimal("10"), new BigDecimal("1.5"), "targetFcr", "ratio").isEmpty());
        assertTrue(ProfileCalibrationService.evaluateDivergence(
                5, 3, new BigDecimal("100"), new BigDecimal("105"),
                new BigDecimal("10"), new BigDecimal("100"), "ym_kg_ha", "kg/ha").isEmpty());
    }

    @Test
    void evaluateDivergence_proposesDampedDiffWhenPersistentDivergenceDetected() {
        Optional<DivergenceEvaluation> opt = ProfileCalibrationService.evaluateDivergence(
                6, 3, new BigDecimal("1.50"), new BigDecimal("1.80"),
                new BigDecimal("10"), new BigDecimal("1.50"), "targetFcr", "ratio");
        assertTrue(opt.isPresent());
        DivergenceEvaluation d = opt.get();
        assertEquals(6, d.sampleCount());
        assertEquals(new BigDecimal("20.00"), d.meanErrorPct());
        assertEquals(0, new BigDecimal("1.65").compareTo(d.suggestedValue()));
        assertTrue(d.confidenceNote().contains("medium"));
    }

    @Test
    void nonManager_deniedAccessToCalibrationEndpoints() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(contains("role in ('owner', 'manager')"), eq(ORG), eq(OPERATOR)))
                .thenReturn(List.of());
        ProfileCalibrationService svc = new ProfileCalibrationService(
                jdbc, mock(OrgProfileService.class), new ObjectMapper(), CLOCK);

        assertThrows(AccessDeniedException.class, () -> svc.list(OPERATOR, ORG, null, null));
        assertThrows(AccessDeniedException.class, () -> svc.get(OPERATOR, ORG, PROPOSAL));
        assertThrows(AccessDeniedException.class, () -> svc.audit(OPERATOR, ORG, PROPOSAL));
        assertThrows(AccessDeniedException.class, () -> svc.scan(OPERATOR, ORG, null, null));
        assertThrows(AccessDeniedException.class, () -> svc.approveAndMint(OPERATOR, ORG, PROPOSAL, null, null));
        assertThrows(AccessDeniedException.class, () -> svc.dismiss(OPERATOR, ORG, PROPOSAL, null, null));
    }

    @Test
    void approveAndMint_mintsNewImmutableVersionAndWritesAudit() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        OrgProfileService orgProfiles = mock(OrgProfileService.class);
        when(jdbc.queryForList(contains("role in ('owner', 'manager')"), eq(ORG), eq(MANAGER)))
                .thenReturn(List.of(Map.of("1", 1)));
        when(jdbc.queryForList(contains("from profile_calibration_proposals"), eq(ORG), eq(PROPOSAL)))
                .thenReturn(List.of(Map.of(
                        "id", PROPOSAL,
                        "domain", "crop",
                        "profile_id", PROFILE,
                        "base_version_id", BASE_VER,
                        "base_version_no", 1,
                        "module_key", "flora.yield",
                        "proposed_json", "{\"params\":{\"ym_kg_ha\":5200}}",
                        "status", "pending")));
        when(orgProfiles.publishVersion(eq(MANAGER), eq(ORG), eq("crop"), eq(PROFILE), any()))
                .thenReturn(new OrgProfileVersionDto(MINTED_VER, PROFILE, 2, "calibrated", OffsetDateTime.now(CLOCK), Map.of()));
        when(jdbc.query(contains("from profile_calibration_proposals"), any(RowMapper.class), any(Object[].class)))
                .thenReturn(List.of(new CalibrationProposalDto(
                        PROPOSAL, ORG, null, "crop", PROFILE, "RICE", "Rice", BASE_VER, 1, "flora.yield", null,
                        5, 3, new BigDecimal("-400"), new BigDecimal("-10"), new BigDecimal("10"),
                        Map.of(), Map.of(), List.of(), "note", false, "approved",
                        MINTED_VER, 2, "Looks good", MANAGER, OffsetDateTime.now(CLOCK), OffsetDateTime.now(CLOCK))));

        ProfileCalibrationService svc = new ProfileCalibrationService(jdbc, orgProfiles, new ObjectMapper(), CLOCK);
        CalibrationProposalDto res = svc.approveAndMint(MANAGER, ORG, PROPOSAL, new CalibrationDecisionRequest("Looks good"), "idem-1");

        assertEquals("approved", res.status());
        assertEquals(MINTED_VER, res.mintedVersionId());
        assertEquals(2, res.mintedVersionNo());
        verify(orgProfiles, times(1)).publishVersion(eq(MANAGER), eq(ORG), eq("crop"), eq(PROFILE), any());
        verify(jdbc, times(1)).update(contains("insert into profile_calibration_audit"),
                eq(ORG), eq(PROPOSAL), eq("approved"), eq("idem-1"), eq(MANAGER), eq("Looks good"), eq(MINTED_VER), eq(2));
    }

    @Test
    void dismiss_rejectsAlreadyDecidedProposal() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(contains("role in ('owner', 'manager')"), eq(ORG), eq(MANAGER)))
                .thenReturn(List.of(Map.of("1", 1)));
        when(jdbc.queryForList(contains("select status from profile_calibration_proposals"), eq(String.class), eq(ORG), eq(PROPOSAL)))
                .thenReturn(List.of("approved"));

        ProfileCalibrationService svc = new ProfileCalibrationService(
                jdbc, mock(OrgProfileService.class), new ObjectMapper(), CLOCK);
        assertThrows(ConflictException.class, () -> svc.dismiss(MANAGER, ORG, PROPOSAL, null, null));
    }
}
