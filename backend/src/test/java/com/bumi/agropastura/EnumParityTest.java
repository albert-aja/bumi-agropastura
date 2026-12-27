package com.bumi.agropastura;

import com.bumi.agropastura.security.FarmScope;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.MemberService;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Pure static cross-layer parity checks (no Docker/DB required):
 * verifies the 4 canonical roles and 12 canonical scope tokens match across SQL, Java, TypeScript, and Dart.
 */
class EnumParityTest {

    private static final Path ROOT = Path.of("..");

    private static String read(Path path) throws IOException {
        assumeTrue(Files.exists(path), path + " not found (run from backend/)");
        return Files.readString(path);
    }

    private static Set<String> quotedTokens(String snippet) {
        Set<String> out = new TreeSet<>();
        Matcher m = Pattern.compile("'([^']+)'").matcher(snippet);
        while (m.find()) out.add(m.group(1));
        return out;
    }

    @Test
    void roles_matchAcrossSqlJavaTypeScriptAndDart() throws IOException {
        Set<String> javaRoles = Arrays.stream(Role.values())
                .map(Role::db)
                .collect(Collectors.toCollection(TreeSet::new));
        assertEquals(4, javaRoles.size());

        // SQL: organization_memberships role CHECK in 001_v1_schema.sql
        String sql = read(ROOT.resolve("supabase/migrations/001_v1_schema.sql"));
        Matcher sqlMatcher = Pattern.compile("create table organization_memberships.*?check \\(role in \\(([^)]+)\\)\\)", Pattern.DOTALL)
                .matcher(sql);
        assertTrue(sqlMatcher.find(), "organization_memberships role CHECK not found");
        assertEquals(javaRoles, quotedTokens(sqlMatcher.group(1)), "SQL vs Java roles mismatch");

        // TypeScript: frontend/src/types/api.ts
        String tsTypes = read(ROOT.resolve("frontend/src/types/api.ts"));
        Matcher tsUnion = Pattern.compile("export type Role = ([^\\n]+)").matcher(tsTypes);
        assertTrue(tsUnion.find(), "TS Role union not found");
        assertEquals(javaRoles, quotedTokens(tsUnion.group(1)), "TS api.ts vs Java roles mismatch");

        // TypeScript: frontend/src/lib/roles.ts RANK keys
        String tsRoles = read(ROOT.resolve("frontend/src/lib/roles.ts"));
        Matcher rankMatcher = Pattern.compile("const RANK: Record<Role, number> = \\{([^}]+)\\}").matcher(tsRoles);
        assertTrue(rankMatcher.find(), "TS RANK map not found");
        Set<String> rankKeys = new TreeSet<>();
        Matcher keyMatcher = Pattern.compile("(\\w+)\\s*:\\s*\\d+").matcher(rankMatcher.group(1));
        while (keyMatcher.find()) rankKeys.add(keyMatcher.group(1));
        assertEquals(javaRoles, rankKeys, "TS roles.ts RANK vs Java roles mismatch");

        // Dart: mobile/lib/core/network/api_models.dart role checks only reference canonical roles
        String dart = read(ROOT.resolve("mobile/lib/core/network/api_models.dart"));
        Matcher dartRoleCheck = Pattern.compile("role == '([^']+)'").matcher(dart);
        Set<String> dartRoles = new TreeSet<>();
        while (dartRoleCheck.find()) dartRoles.add(dartRoleCheck.group(1));
        assertFalse(dartRoles.isEmpty(), "No Dart role checks found");
        assertTrue(javaRoles.containsAll(dartRoles), "Dart uses non-canonical roles: " + dartRoles);
    }

    @Test
    void scopes_matchAcrossSqlJavaTypeScriptAndDart() throws IOException {
        Set<String> javaScopes = new TreeSet<>(FarmScope.TOKENS);
        assertEquals(12, javaScopes.size());
        assertEquals(javaScopes, new TreeSet<>(MemberService.SCOPE_TOKENS), "MemberService.SCOPE_TOKENS must match FarmScope");

        // SQL: ck_fm_scopes in 071_aquaculture_foundation.sql
        String sql71 = read(ROOT.resolve("supabase/migrations/071_aquaculture_foundation.sql"));
        Matcher sql71Matcher = Pattern.compile("ck_fm_scopes check \\(.*?scopes <@ array\\[([^\\]]+)\\]", Pattern.DOTALL)
                .matcher(sql71);
        assertTrue(sql71Matcher.find(), "ck_fm_scopes not found in 071");
        assertEquals(javaScopes, quotedTokens(sql71Matcher.group(1)), "SQL 071 ck_fm_scopes vs Java FarmScope mismatch");

        // SQL: ck_omi_scopes in 083_team_memberships.sql
        String sql83 = read(ROOT.resolve("supabase/migrations/083_team_memberships.sql"));
        Matcher sql83Matcher = Pattern.compile("ck_omi_scopes check \\(.*?scopes <@ array\\[([^\\]]+)\\]", Pattern.DOTALL)
                .matcher(sql83);
        assertTrue(sql83Matcher.find(), "ck_omi_scopes not found in 083");
        assertEquals(javaScopes, quotedTokens(sql83Matcher.group(1)), "SQL 083 ck_omi_scopes vs Java FarmScope mismatch");

        // TypeScript: frontend/src/components/TeamScopes.tsx
        String tsTeam = read(ROOT.resolve("frontend/src/components/TeamScopes.tsx"));
        Matcher teamMatcher = Pattern.compile("export const SCOPE_TOKENS = \\[([^\\]]+)\\]", Pattern.DOTALL).matcher(tsTeam);
        assertTrue(teamMatcher.find(), "TeamScopes SCOPE_TOKENS not found");
        assertEquals(javaScopes, quotedTokens(teamMatcher.group(1)), "TS TeamScopes vs Java FarmScope mismatch");

        // TypeScript: frontend/src/lib/menuRegistry.ts
        String tsMenu = read(ROOT.resolve("frontend/src/lib/menuRegistry.ts"));
        Matcher menuMatcher = Pattern.compile("export const SCOPE_TOKENS = \\[([^\\]]+)\\]", Pattern.DOTALL).matcher(tsMenu);
        assertTrue(menuMatcher.find(), "menuRegistry SCOPE_TOKENS not found");
        assertEquals(javaScopes, quotedTokens(menuMatcher.group(1)), "TS menuRegistry vs Java FarmScope mismatch");

        // Dart: every literal passed to hasScope('...') in mobile/lib/ must be in the 12 canonical tokens
        Path mobileLib = ROOT.resolve("mobile/lib");
        assumeTrue(Files.exists(mobileLib), "mobile/lib not found");
        Set<String> dartScopes = new TreeSet<>();
        Pattern hasScopePattern = Pattern.compile("hasScope\\('([^']+)'\\)");
        try (Stream<Path> files = Files.walk(mobileLib)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".dart")).toList()) {
                Matcher m = hasScopePattern.matcher(Files.readString(file));
                while (m.find()) dartScopes.add(m.group(1));
            }
        }
        assertFalse(dartScopes.isEmpty(), "No Dart hasScope() literals found");
        assertTrue(javaScopes.containsAll(dartScopes), "Dart uses unknown scopes: " + dartScopes);
    }
}
