package com.bumi.agropastura.notify;

import com.bumi.agropastura.security.Role;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * Resolves push recipients for a farm using the exact same rules as {@code FarmAccessGuard.effectiveRole}:
 * - user must belong to the farm's organization;
 * - org owner/manager holds that role on every farm in the org;
 * - org supervisor/field_operator requires a farm_memberships row;
 * - effective role is the highest of the two;
 * - excludes users who opted out of fire notifications or match {@code except}.
 */
@Component
@RequiredArgsConstructor
public class RecipientQuery {

    public record Recipient(UUID userId, String token, String locale) {
    }

    private final JdbcTemplate jdbc;

    public List<Recipient> forFarm(UUID farmId, Role min, UUID except) {
        return jdbc.query("""
                with ranked as (
                    select om.user_id,
                           greatest(
                               case om.role
                                   when 'owner' then 4
                                   when 'manager' then 3
                                   else 0
                               end,
                               coalesce(case fm.role
                                   when 'owner' then 4
                                   when 'manager' then 3
                                   when 'supervisor' then 2
                                   when 'field_operator' then 1
                                   else 0
                               end, 0)
                           ) as role_rank
                    from farms f
                    join organization_memberships om on om.organization_id = f.organization_id
                    left join farm_memberships fm on fm.farm_id = f.id and fm.user_id = om.user_id
                    where f.id = ?
                )
                select r.user_id, pt.token, pt.locale
                from ranked r
                join push_tokens pt on pt.user_id = r.user_id
                left join notification_prefs np on np.user_id = r.user_id
                where r.role_rank >= ?
                  and coalesce(np.fire, true) = true
                  and (?::uuid is null or r.user_id <> ?::uuid)
                order by r.user_id, pt.token""",
                (rs, i) -> new Recipient(
                        rs.getObject(1, UUID.class),
                        rs.getString(2),
                        rs.getString(3)),
                farmId, min.rank(), except, except);
    }
}
