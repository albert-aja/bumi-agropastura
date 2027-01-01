package com.bumi.agropastura.setup;

import com.bumi.agropastura.setup.SetupDtos.DemoFarmResultDto;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Opt-in training sandbox farm provisioning, strictly disabled unless
 * {@code bumi.demo.enabled=true}. Never alters production seeds or existing estates.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DemoFarmService {

    private final JdbcTemplate jdbc;

    @Value("${bumi.demo.enabled:false}")
    private boolean demoEnabled;

    public boolean isEnabled() {
        return demoEnabled;
    }

    @Transactional
    public DemoFarmResultDto provision(UUID organizationId, UUID actorId) {
        if (!demoEnabled) {
            throw new AccessDeniedException("Training demo farm provisioning is disabled in this environment");
        }
        List<String> roles = jdbc.queryForList(
                "select role from organization_memberships"
                        + " where organization_id = ? and user_id = ? and revoked_at is null",
                String.class, organizationId, actorId);
        if (roles.isEmpty() || !"owner".equals(roles.get(0))) {
            throw new AccessDeniedException("access denied");
        }
        String suffix = UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        String code = "DEMO-" + suffix;
        String name = "[TRAINING] Demo Farm " + suffix;

        UUID farmId = jdbc.queryForObject(
                "insert into farms (organization_id, code, name, timezone, latitude, longitude)"
                        + " values (?, ?, ?, 'Asia/Jakarta', -6.9175, 107.6191) returning id",
                UUID.class,
                organizationId, code, name);

        jdbc.update(
                "insert into farm_memberships (farm_id, user_id, role, scopes)"
                        + " values (?, ?, 'owner', array['all']::text[])"
                        + " on conflict (farm_id, user_id) do nothing",
                farmId, actorId);

        UUID blockId = jdbc.queryForObject(
                "insert into blocks (farm_id, code, name, area_m2)"
                        + " values (?, 'BLK-DEMO', 'Demo Block A', 2500) returning id",
                UUID.class, farmId);

        List<UUID> soilIds = jdbc.queryForList(
                "select id from soil_profile_versions order by created_at asc limit 1",
                UUID.class);
        UUID zoneAId = null;
        if (!soilIds.isEmpty()) {
            UUID soilId = soilIds.get(0);
            zoneAId = jdbc.queryForObject(
                    "insert into zones (farm_id, block_id, code, name, zone_type, area_m2, soil_profile_version_id)"
                            + " values (?, ?, 'Z-DEMO-1', 'Demo Tomato Bed', 'field', 1250, ?) returning id",
                    UUID.class, farmId, blockId, soilId);
            jdbc.update(
                    "insert into zones (farm_id, block_id, code, name, zone_type, area_m2, soil_profile_version_id)"
                            + " values (?, ?, 'Z-DEMO-2', 'Demo Leafy Bed', 'field', 1250, ?)",
                    farmId, blockId, soilId);
        }

        UUID lineId = jdbc.queryForObject(
                "insert into irrigation_lines (farm_id, code, name, flow_rate_l_min)"
                        + " values (?, 'LN-DEMO-1', 'Demo Drip Line', 40) returning id",
                UUID.class, farmId);
        if (zoneAId != null) {
            jdbc.update(
                    "insert into zone_irrigation_lines (farm_id, zone_id, irrigation_line_id, share)"
                            + " values (?, ?, ?, ?)",
                    farmId, zoneAId, lineId, new BigDecimal("1.00"));
        }

        boolean batchCreated = false;
        if (zoneAId != null) {
            List<UUID> cropIds = jdbc.queryForList(
                    "select id from crop_profile_versions order by created_at asc limit 1",
                    UUID.class);
            if (!cropIds.isEmpty()) {
                jdbc.update(
                        "insert into batches (farm_id, zone_id, subarea_key, crop_profile_version_id, status, start_date, stage, created_by)"
                                + " values (?, ?, '', ?, 'planned', ?, 'initial', ?)",
                        farmId, zoneAId, cropIds.get(0), Date.valueOf(LocalDate.now().plusDays(1)), actorId);
                batchCreated = true;
            }
        }

        log.info("farm.demo_provisioned org={} farm={} actor={} code={}", organizationId, farmId, actorId, code);

        return new DemoFarmResultDto(farmId, code, name, zoneAId != null ? 2 : 0, batchCreated ? 1 : 0);
    }
}
