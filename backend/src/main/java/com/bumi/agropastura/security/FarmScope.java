package com.bumi.agropastura.security;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Single Java source of truth for the 13 canonical farm domain scopes.
 * Matches ck_fm_scopes in SQL migrations, TeamScopes/menuRegistry in Web, and hasScope() checks in Mobile.
 */
public enum FarmScope {
    ALL("all"),
    CROP("crop"),
    LIVESTOCK("livestock"),
    INVENTORY("inventory"),
    EQUIPMENT("equipment"),
    POST_PRODUCTION("post_production"),
    COMMERCE("commerce"),
    WATER("water"),
    SENSORS("sensors"),
    MAP("map"),
    FIELD_OPS("field_ops"),
    AQUACULTURE("aquaculture"),
    BIOCONVERSION("bioconversion");

    private final String token;

    FarmScope(String token) {
        this.token = token;
    }

    public String token() {
        return token;
    }

    public static final List<String> ORDERED_TOKENS = Arrays.stream(values())
            .map(FarmScope::token)
            .toList();

    public static final Set<String> TOKENS = Set.copyOf(new LinkedHashSet<>(ORDERED_TOKENS));
}
