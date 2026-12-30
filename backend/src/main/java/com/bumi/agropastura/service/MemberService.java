package com.bumi.agropastura.service;

import com.bumi.agropastura.dto.MemberDtos.MemberDto;
import com.bumi.agropastura.setup.SetupException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Who works on a farm, and the name to show for them. */
@Slf4j
@Service
@RequiredArgsConstructor
public class MemberService {

    private static final int MAX_NAME = 100;
    private static final int MAX_TYPED_NAME = 80;

    /** Same list as the ck_fm_scopes check constraint (consolidated in FarmScope). */
    public static final Set<String> SCOPE_TOKENS = com.bumi.agropastura.security.FarmScope.TOKENS;

    /** Same rule as FarmAccessGuard: an org owner or manager is on every farm; others need a farm membership. */
    private static final String MEMBERS = "select om.user_id, p.display_name,"
            + " case when om.role in ('owner', 'manager') then array['all']::text[] else fm.scopes end as scopes,"
            + " case when om.role = 'owner' then 'owner'"
            + " when om.role = 'manager' or fm.role = 'manager' then 'manager' else fm.role end as role"
            + " from farms f join organization_memberships om on om.organization_id = f.organization_id"
            + " left join farm_memberships fm on fm.farm_id = f.id and fm.user_id = om.user_id and fm.revoked_at is null"
            + " left join user_profiles p on p.user_id = om.user_id"
            + " where f.id = ? and om.revoked_at is null and (om.role in ('owner', 'manager') or fm.user_id is not null)";

    private final JdbcTemplate jdbc;

    public List<MemberDto> list(UUID farmId) {
        return jdbc.query(MEMBERS + " order by p.display_name nulls last, om.user_id",
                (rs, i) -> new MemberDto(rs.getObject("user_id", UUID.class), rs.getString("role"),
                        rs.getString("display_name"), scopes(rs.getArray("scopes"))),
                farmId);
    }

    /** Replaces the scopes of an existing farm membership; the member is returned as listed. */
    public MemberDto setScopes(UUID farmId, UUID userId, List<String> scopes) {
        if (scopes == null || scopes.isEmpty()) throw new IllegalArgumentException("scopes must not be empty");
        List<String> clean = scopes.stream().distinct().toList();
        if (!SCOPE_TOKENS.containsAll(clean)) throw new IllegalArgumentException("unknown scope");
        // tokens are checked against the fixed list above, so joining them is safe
        int rows = jdbc.update("update farm_memberships set scopes = string_to_array(?, ',') where farm_id = ? and user_id = ? and revoked_at is null",
                String.join(",", clean), farmId, userId);
        if (rows == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "member has no farm membership");
        return list(farmId).stream().filter(m -> userId.equals(m.userId())).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "member not found"));
    }

    private static List<String> scopes(java.sql.Array array) throws java.sql.SQLException {
        if (array == null) return List.of("all");
        String[] raw = (String[]) array.getArray();
        return raw.length == 0 ? List.of("all") : List.of(raw);
    }

    public boolean isMember(UUID farmId, UUID userId) {
        return !jdbc.queryForList(MEMBERS + " and om.user_id = ?", farmId, userId).isEmpty();
    }

    /** Null when the person has no stored name yet. */
    public String displayName(UUID userId) {
        return jdbc.queryForList("select display_name from user_profiles where user_id = ?", String.class, userId)
                .stream().findFirst().orElse(null);
    }

    /** Stores the name the person typed; returns it as stored. */
    public String rename(UUID userId, String raw, String rawEmail) {
        String name = raw == null ? "" : raw.strip();
        if (name.isEmpty() || name.codePointCount(0, name.length()) > MAX_TYPED_NAME
                || name.codePoints().anyMatch(c -> Character.isISOControl(c) || c == 0x2028 || c == 0x2029)) {
            throw new SetupException("VALIDATION_ERROR",
                    "displayName must be 1 to " + MAX_TYPED_NAME + " characters without control characters");
        }
        jdbc.update("insert into user_profiles (user_id, display_name, email) values (?, ?, ?) on conflict (user_id)"
                        + " do update set display_name = excluded.display_name, updated_at = now()",
                userId, name, email(rawEmail));
        return name;
    }

    private static String email(String raw) {
        return raw == null || raw.isBlank() ? null : raw.trim().toLowerCase(java.util.Locale.ROOT);
    }

    /**
     * Gives the caller a first display name from the token and keeps the lowercased email current.
     * A stored name is never overwritten, so one the person edited stays.
     */
    public void remember(Jwt jwt) {
        String name = name(jwt);
        String email = email(jwt.getClaimAsString("email"));
        if (name == null && email == null) return;
        String storedName = name != null ? name : (email != null ? cut(email.substring(0, Math.max(0, email.indexOf('@')))) : null);
        if (storedName == null || storedName.isBlank()) return;
        try {
            jdbc.update("insert into user_profiles (user_id, display_name, email) values (?, ?, ?) on conflict (user_id)"
                    + " do update set email = excluded.email, updated_at = now()"
                    + " where excluded.email is not null and user_profiles.email is distinct from excluded.email",
                    UUID.fromString(jwt.getSubject()), storedName, email);
        } catch (DataAccessException e) {
            // a name is a convenience: sign-in must not fail over it
            log.warn("could not store the display name: {}", e.getMessage());
        }
    }

    private static String name(Jwt jwt) {
        Object metadata = jwt.getClaims().get("user_metadata");
        if (metadata instanceof Map<?, ?> m) {
            for (String key : new String[]{"full_name", "name"}) {
                if (m.get(key) instanceof String s && !s.isBlank()) return cut(s);
            }
        }
        String email = jwt.getClaimAsString("email");
        if (email == null) return null;
        String local = email.substring(0, Math.max(0, email.indexOf('@')));
        return local.isBlank() ? null : cut(local);
    }

    private static String cut(String s) {
        String trimmed = s.strip();
        return trimmed.length() <= MAX_NAME ? trimmed : trimmed.substring(0, MAX_NAME).strip();
    }
}
