package com.bumi.agropastura.service;

import com.bumi.agropastura.dto.MemberDtos.MemberDto;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Who works on a farm, and the name to show for them. */
@Slf4j
@Service
@RequiredArgsConstructor
public class MemberService {

    private static final int MAX_NAME = 100;

    /** Same rule as FarmAccessGuard: an org owner or manager is on every farm; others need a farm membership. */
    private static final String MEMBERS = "select om.user_id, p.display_name, case when om.role = 'owner' then 'owner'"
            + " when om.role = 'manager' or fm.role = 'manager' then 'manager' else fm.role end as role"
            + " from farms f join organization_memberships om on om.organization_id = f.organization_id"
            + " left join farm_memberships fm on fm.farm_id = f.id and fm.user_id = om.user_id"
            + " left join user_profiles p on p.user_id = om.user_id"
            + " where f.id = ? and (om.role in ('owner', 'manager') or fm.user_id is not null)";

    private final JdbcTemplate jdbc;

    public List<MemberDto> list(UUID farmId) {
        return jdbc.query(MEMBERS + " order by p.display_name nulls last, om.user_id",
                (rs, i) -> new MemberDto(rs.getObject("user_id", UUID.class), rs.getString("role"),
                        rs.getString("display_name")),
                farmId);
    }

    public boolean isMember(UUID farmId, UUID userId) {
        return !jdbc.queryForList(MEMBERS + " and om.user_id = ?", farmId, userId).isEmpty();
    }

    /** Keeps the caller's display name current; a token without any name leaves it as it is. */
    public void remember(Jwt jwt) {
        String name = name(jwt);
        if (name == null) return;
        try {
            jdbc.update("insert into user_profiles (user_id, display_name) values (?, ?) on conflict (user_id)"
                    + " do update set display_name = excluded.display_name, updated_at = now()"
                    + " where user_profiles.display_name <> excluded.display_name",
                    UUID.fromString(jwt.getSubject()), name);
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
