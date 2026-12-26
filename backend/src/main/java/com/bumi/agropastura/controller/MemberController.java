package com.bumi.agropastura.controller;

import com.bumi.agropastura.dto.MemberDtos.MemberDto;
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
}
