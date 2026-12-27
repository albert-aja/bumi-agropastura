package com.bumi.agropastura.team;

import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.service.IdempotencyService;
import com.bumi.agropastura.team.OrgTeamDtos.*;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/** Organization-level team & membership management (owner only). DB-only invites, no external Auth Admin API. */
@RestController
@RequestMapping("/api/v1/organizations/{organizationId}/team")
@RequiredArgsConstructor
public class OrgTeamController {

    private final OrgTeamService team;
    private final IdempotencyService idempotency;

    @GetMapping
    public OrgTeamDto getTeam(Authentication auth, @PathVariable UUID organizationId) {
        return team.getTeam(FarmAccessGuard.userId(auth), organizationId);
    }

    @PostMapping("/invites")
    public InviteOutcomeDto invite(Authentication auth,
                                   @PathVariable UUID organizationId,
                                   @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                   @Valid @RequestBody CreateInviteRequest req) {
        UUID caller = FarmAccessGuard.userId(auth);
        if (req.farmId() != null && idempotencyKey != null && !idempotencyKey.isBlank()) {
            return idempotency.executeAtomic(req.farmId(), caller, "POST /organizations/" + organizationId + "/team/invites",
                    idempotencyKey, req, 200, () -> team.invite(caller, organizationId, req), InviteOutcomeDto.class);
        }
        return team.invite(caller, organizationId, req);
    }

    @PostMapping("/invites/{inviteId}/revoke")
    public void revokeInvite(Authentication auth,
                             @PathVariable UUID organizationId,
                             @PathVariable UUID inviteId) {
        team.revokeInvite(FarmAccessGuard.userId(auth), organizationId, inviteId);
    }

    @PatchMapping("/members/{userId}")
    public void updateMember(Authentication auth,
                             @PathVariable UUID organizationId,
                             @PathVariable UUID userId,
                             @Valid @RequestBody UpdateOrgMemberRequest req) {
        team.updateMember(FarmAccessGuard.userId(auth), organizationId, userId, req);
    }

    @PutMapping("/members/{userId}/farms/{farmId}")
    public void upsertFarmAssignment(Authentication auth,
                                     @PathVariable UUID organizationId,
                                     @PathVariable UUID userId,
                                     @PathVariable UUID farmId,
                                     @Valid @RequestBody UpsertFarmAssignmentRequest req) {
        team.upsertFarmAssignment(FarmAccessGuard.userId(auth), organizationId, userId, farmId, req);
    }
}
