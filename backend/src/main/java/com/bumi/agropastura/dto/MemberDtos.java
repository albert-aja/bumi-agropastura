package com.bumi.agropastura.dto;

import java.util.List;
import java.util.UUID;

public final class MemberDtos {

    private MemberDtos() {
    }

    /**
     * {@code displayName} is null until the member has signed in. {@code scopes} is {@code ["all"]} for an
     * organization owner or manager and for a membership without an explicit list.
     */
    public record MemberDto(UUID userId, String role, String displayName, List<String> scopes) {
    }

    /** Replaces the full scope list of one farm member. */
    public record ScopesRequest(List<String> scopes) {
    }
}
