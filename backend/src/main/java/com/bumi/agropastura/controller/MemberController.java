package com.bumi.agropastura.controller;

import com.bumi.agropastura.dto.MemberDtos.MemberDto;
import com.bumi.agropastura.dto.MemberDtos.ScopesRequest;
import org.springframework.security.access.AccessDeniedException;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.MemberService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/** Names for assignee pickers and report authors. */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class MemberController {

    private final FarmAccessGuard guard;
    private final MemberService members;

    @GetMapping("/farms/{farmId}/members")
    public List<MemberDto> members(Authentication auth, @PathVariable UUID farmId) {
        guard.requireScope(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR, "field_ops");
        return members.list(farmId);
    }

    /** Org owner only (as the database policy on farm_memberships): replaces the member's scope list. */
    @PutMapping("/farms/{farmId}/members/{userId}/scopes")
    public MemberDto setScopes(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID userId,
                               @RequestBody ScopesRequest body) {
        UUID caller = FarmAccessGuard.userId(auth);
        guard.require(caller, farmId, Role.OWNER);
        if (!guard.isOrganizationOwner(caller, farmId)) throw new AccessDeniedException("access denied");
        return members.setScopes(farmId, userId, body == null ? null : body.scopes());
    }
}
