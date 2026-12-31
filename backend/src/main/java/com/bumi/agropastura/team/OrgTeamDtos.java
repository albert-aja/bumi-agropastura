package com.bumi.agropastura.team;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** DTOs and requests for organization-level team & membership management. */
public final class OrgTeamDtos {

    private OrgTeamDtos() {}

    public record OrgFarmRefDto(UUID farmId, String name, String code) {}

    public record MemberFarmAssignmentDto(
            UUID farmId,
            String farmName,
            String role,
            List<String> scopes,
            boolean active,
            OffsetDateTime expiresAt
    ) {}

    public record OrgMemberDto(
            UUID userId,
            String email,
            String displayName,
            String orgRole,
            boolean active,
            OffsetDateTime revokedAt,
            List<MemberFarmAssignmentDto> farmAssignments
    ) {}

    public record PendingInviteDto(
            UUID id,
            String email,
            String orgRole,
            UUID farmId,
            String farmName,
            String farmRole,
            List<String> scopes,
            UUID invitedBy,
            OffsetDateTime createdAt
    ) {}

    public record OrgTeamDto(
            UUID organizationId,
            String organizationName,
            List<OrgFarmRefDto> farms,
            List<OrgMemberDto> members,
            List<PendingInviteDto> pendingInvites
    ) {}

    public record InviteOutcomeDto(
            String outcome,
            UUID userId,
            UUID inviteId
    ) {}

    public record CreateInviteRequest(
            @NotBlank String email,
            @NotBlank String orgRole,
            UUID farmId,
            String farmRole,
            List<String> scopes,
            OffsetDateTime expiresAt
    ) {}

    public record UpdateOrgMemberRequest(
            String orgRole,
            Boolean active
    ) {}

    public record UpsertFarmAssignmentRequest(
            @NotBlank String role,
            List<String> scopes,
            @NotNull Boolean active,
            OffsetDateTime expiresAt
    ) {}
}
