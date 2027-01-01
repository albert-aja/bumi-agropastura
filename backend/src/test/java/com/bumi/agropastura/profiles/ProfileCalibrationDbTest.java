package com.bumi.agropastura.profiles;

import com.bumi.agropastura.profiles.ProfileCalibrationDtos.CalibrationAuditDto;
import com.bumi.agropastura.profiles.ProfileCalibrationDtos.CalibrationDecisionRequest;
import com.bumi.agropastura.profiles.ProfileCalibrationDtos.CalibrationProposalDto;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class ProfileCalibrationDbTest {

    private static final UUID ORG = UUID.fromString("a0000000-0000-0000-0000-000000000001");
    private static final UUID MANAGER = UUID.fromString("b0000000-0000-0000-0000-000000000002");
    private static final UUID OPERATOR = UUID.fromString("b0000000-0000-0000-0000-000000000004");

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired ProfileCalibrationService calibration;
    @Autowired OrgProfileService orgProfiles;
    @Autowired ObjectMapper json;
    @Autowired Clock clock;

    @Test
    void approveMintsNewImmutableCropVersion_priorUntouched_andAuditIsAppendOnly() {
        UUID profileId = jdbc.queryForObject(
                "insert into crop_profiles (organization_id, code, name, category)"
                        + " values (?, 'CAL_TEST_' || left(gen_random_uuid()::text, 6), 'Cal Test Crop', 'annual_row')"
                        + " returning id",
                UUID.class, ORG);
        UUID v1Id = jdbc.queryForObject(
                "insert into crop_profile_versions (crop_profile_id, version, params, notes)"
                        + " values (?, 1, '{\"ym_kg_ha\": 4000}'::jsonb, 'Initial v1') returning id",
                UUID.class, profileId);

        UUID propId = jdbc.queryForObject("""
                insert into profile_calibration_proposals (
                    organization_id, domain, profile_id, base_version_id, base_version_no,
                    module_key, sample_count, min_sample_threshold, mean_error, mean_error_pct,
                    divergence_threshold_pct, current_params, proposed_params, diff_summary,
                    confidence_note, status, created_by)
                values (?, 'crop', ?, ?, 1, 'flora.yield', 5, 3, 800.0, 20.0, 10.0,
                        '{"params":{"ym_kg_ha":4000}}'::jsonb,
                        '{"params":{"ym_kg_ha":4400}}'::jsonb,
                        '[{"param":"ym_kg_ha","current":4000,"proposed":4400,"delta":400,"deltaPct":10,"unit":"kg/ha"}]'::jsonb,
                        'Based on 5 completed samples (confidence: medium).', 'pending', ?)
                returning id
                """, UUID.class, ORG, profileId, v1Id, MANAGER);

        // Non-manager cannot view or approve
        assertThrows(AccessDeniedException.class, () -> calibration.list(OPERATOR, ORG, "crop", "pending"));
        assertThrows(AccessDeniedException.class, () -> calibration.approveAndMint(OPERATOR, ORG, propId, null, "op-try"));

        // Approve & mint with idempotency key
        CalibrationProposalDto approved = calibration.approveAndMint(
                MANAGER, ORG, propId, new CalibrationDecisionRequest("Approved for next season"), "idem-approve-1");
        assertEquals("approved", approved.status());
        assertEquals(2, approved.mintedVersionNo());
        assertNotNull(approved.mintedVersionId());
        assertNotEquals(v1Id, approved.mintedVersionId());

        // Replay with same Idempotency-Key returns same approved proposal without minting v3
        CalibrationProposalDto replayed = calibration.approveAndMint(
                MANAGER, ORG, propId, new CalibrationDecisionRequest("Approved for next season"), "idem-approve-1");
        assertEquals(approved.mintedVersionId(), replayed.mintedVersionId());

        Integer verCount = jdbc.queryForObject(
                "select count(*) from crop_profile_versions where crop_profile_id = ?", Integer.class, profileId);
        assertEquals(2, verCount);

        // Prior v1 row untouched
        String v1Params = jdbc.queryForObject(
                "select params::text from crop_profile_versions where id = ?", String.class, v1Id);
        assertTrue(v1Params.contains("4000"));

        // Audit trail recorded and strictly immutable
        List<CalibrationAuditDto> audits = calibration.audit(MANAGER, ORG, propId);
        assertFalse(audits.isEmpty());
        assertEquals("approved", audits.get(0).action());
        DataAccessException ex = assertThrows(DataAccessException.class, () ->
                jdbc.update("delete from profile_calibration_audit where id = ?", audits.get(0).id()));
        assertTrue(String.valueOf(ex.getMessage()).contains("append-only"));
    }

    @Test
    void dismiss_updatesStatusAndAppendsAudit() {
        UUID profileId = jdbc.queryForObject(
                "insert into crop_profiles (organization_id, code, name, category)"
                        + " values (?, 'CAL_DISM_' || left(gen_random_uuid()::text, 6), 'Cal Dismiss Crop', 'annual_row')"
                        + " returning id",
                UUID.class, ORG);
        UUID v1Id = jdbc.queryForObject(
                "insert into crop_profile_versions (crop_profile_id, version, params, notes)"
                        + " values (?, 1, '{\"ym_kg_ha\": 4000}'::jsonb, 'Initial v1') returning id",
                UUID.class, profileId);
        UUID propId = jdbc.queryForObject("""
                insert into profile_calibration_proposals (
                    organization_id, domain, profile_id, base_version_id, base_version_no,
                    module_key, sample_count, min_sample_threshold, mean_error, mean_error_pct,
                    divergence_threshold_pct, current_params, proposed_params, diff_summary,
                    confidence_note, status, created_by)
                values (?, 'crop', ?, ?, 1, 'flora.yield', 4, 3, -500.0, -12.5, 10.0,
                        '{"params":{"ym_kg_ha":4000}}'::jsonb,
                        '{"params":{"ym_kg_ha":3750}}'::jsonb,
                        '[{"param":"ym_kg_ha","current":4000,"proposed":3750,"delta":-250,"deltaPct":-6.25,"unit":"kg/ha"}]'::jsonb,
                        'Based on 4 completed samples (confidence: low).', 'pending', ?)
                returning id
                """, UUID.class, ORG, profileId, v1Id, MANAGER);

        CalibrationProposalDto dismissed = calibration.dismiss(
                MANAGER, ORG, propId, new CalibrationDecisionRequest("Drought anomaly"), "idem-dism-1");
        assertEquals("dismissed", dismissed.status());
        assertEquals("Drought anomaly", dismissed.decisionNote());
        assertNull(dismissed.mintedVersionId());

        List<CalibrationAuditDto> audits = calibration.audit(MANAGER, ORG, propId);
        assertEquals("dismissed", audits.get(0).action());
    }
}
