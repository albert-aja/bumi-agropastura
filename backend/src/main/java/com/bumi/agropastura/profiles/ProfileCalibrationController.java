package com.bumi.agropastura.profiles;

import com.bumi.agropastura.profiles.ProfileCalibrationDtos.CalibrationAuditDto;
import com.bumi.agropastura.profiles.ProfileCalibrationDtos.CalibrationDecisionRequest;
import com.bumi.agropastura.profiles.ProfileCalibrationDtos.CalibrationProposalDto;
import com.bumi.agropastura.profiles.ProfileCalibrationDtos.ScanCalibrationRequest;
import com.bumi.agropastura.security.FarmAccessGuard;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Manager-only API for advisory self-calibrating profile diff proposals. */
@RestController
@RequestMapping("/api/v1/organizations/{organizationId}/profiles/calibration-proposals")
@RequiredArgsConstructor
public class ProfileCalibrationController {

    private final ProfileCalibrationService calibration;

    @GetMapping
    public List<CalibrationProposalDto> list(
            Authentication auth,
            @PathVariable UUID organizationId,
            @RequestParam(required = false) String domain,
            @RequestParam(required = false) String status) {
        return calibration.list(FarmAccessGuard.userId(auth), organizationId, domain, status);
    }

    @GetMapping("/{proposalId}")
    public CalibrationProposalDto get(
            Authentication auth,
            @PathVariable UUID organizationId,
            @PathVariable UUID proposalId) {
        return calibration.get(FarmAccessGuard.userId(auth), organizationId, proposalId);
    }

    @GetMapping("/{proposalId}/audit")
    public List<CalibrationAuditDto> audit(
            Authentication auth,
            @PathVariable UUID organizationId,
            @PathVariable UUID proposalId) {
        return calibration.audit(FarmAccessGuard.userId(auth), organizationId, proposalId);
    }

    @PostMapping("/scan")
    @ResponseStatus(HttpStatus.CREATED)
    public List<CalibrationProposalDto> scan(
            Authentication auth,
            @PathVariable UUID organizationId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody(required = false) ScanCalibrationRequest req) {
        return calibration.scan(FarmAccessGuard.userId(auth), organizationId, req, idempotencyKey);
    }

    @PostMapping("/{proposalId}/approve")
    public CalibrationProposalDto approve(
            Authentication auth,
            @PathVariable UUID organizationId,
            @PathVariable UUID proposalId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody(required = false) CalibrationDecisionRequest req) {
        return calibration.approveAndMint(FarmAccessGuard.userId(auth), organizationId, proposalId, req, idempotencyKey);
    }

    @PostMapping("/{proposalId}/dismiss")
    public CalibrationProposalDto dismiss(
            Authentication auth,
            @PathVariable UUID organizationId,
            @PathVariable UUID proposalId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody(required = false) CalibrationDecisionRequest req) {
        return calibration.dismiss(FarmAccessGuard.userId(auth), organizationId, proposalId, req, idempotencyKey);
    }
}
