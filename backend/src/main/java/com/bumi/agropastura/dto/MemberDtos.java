package com.bumi.agropastura.dto;

import java.util.UUID;

public final class MemberDtos {

    private MemberDtos() {
    }

    /** {@code displayName} is null until the member has signed in. */
    public record MemberDto(UUID userId, String role, String displayName) {
    }
}
