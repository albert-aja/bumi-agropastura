package com.bumi.agropastura.setup;

import com.bumi.agropastura.security.TenantContext;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Platform-operator onboarding service: mints single-use {@code setup_codes} tokens and provisions
 * organizations without manual SQL. Only invoked after constant-time bootstrap-key verification.
 */
@Service
@RequiredArgsConstructor
public class AdminBootstrapService {

    public static final int DEFAULT_EXPIRES_IN_HOURS = 72;

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public record SetupCodeRequest(
            @Size(max = 200) String note,
            @Min(1) @Max(720) Integer expiresInHours) {}

    public record SetupCodeResponse(
            UUID setupCodeId,
            String code,
            OffsetDateTime expiresAt) {}

    public record OrganizationBootstrapRequest(
            @NotBlank @Size(max = 160) String companyName,
            UUID ownerUserId,
            @Size(max = 200) String note,
            @Min(1) @Max(720) Integer expiresInHours) {}

    public record OrganizationBootstrapResponse(
            UUID organizationId,
            UUID setupCodeId,
            String setupCode,
            OffsetDateTime expiresAt) {}

    @Transactional
    public SetupCodeResponse mintSetupCode(SetupCodeRequest req) {
        int hours = req != null && req.expiresInHours() != null ? req.expiresInHours() : DEFAULT_EXPIRES_IN_HOURS;
        String note = req != null && req.note() != null && !req.note().isBlank() ? req.note().trim() : null;
        return TenantContext.asServer(() -> insertSetupCode(note, hours));
    }

    @Transactional
    public OrganizationBootstrapResponse bootstrapOrganization(OrganizationBootstrapRequest req) {
        String name = req.companyName().trim();
        if (req.ownerUserId() != null) {
            return TenantContext.asServer(() -> {
                UUID orgId = jdbc.queryForObject(
                        "insert into organizations (name) values (?) returning id",
                        UUID.class, name);
                jdbc.query("select pin_water_balance_v1(?)", rs -> {}, orgId);
                jdbc.update(
                        "insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'owner')",
                        orgId, req.ownerUserId());
                return new OrganizationBootstrapResponse(orgId, null, null, null);
            });
        }
        int hours = req.expiresInHours() != null ? req.expiresInHours() : DEFAULT_EXPIRES_IN_HOURS;
        String note = req.note() != null && !req.note().isBlank() ? req.note().trim() : name;
        SetupCodeResponse minted = TenantContext.asServer(() -> insertSetupCode(note, hours));
        return new OrganizationBootstrapResponse(null, minted.setupCodeId(), minted.code(), minted.expiresAt());
    }

    private SetupCodeResponse insertSetupCode(String note, int hours) {
        String code = SetupCodes.generate();
        String hash = SetupCodes.hash(code);
        OffsetDateTime expiresAt = OffsetDateTime.now(clock).plusHours(hours);
        UUID id = jdbc.queryForObject(
                "insert into setup_codes (code_hash, note, expires_at) values (?, ?, ?) returning id",
                UUID.class, hash, note, expiresAt);
        return new SetupCodeResponse(id, code, expiresAt);
    }
}
