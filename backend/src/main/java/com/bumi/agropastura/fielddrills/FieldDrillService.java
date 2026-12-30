package com.bumi.agropastura.fielddrills;

import com.bumi.agropastura.fielddrills.FieldDrillDtos.*;
import com.bumi.agropastura.service.MemberService;
import com.bumi.agropastura.service.WorkOrderService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

/** Manages opt-in Field Drill badge sharing per user and per farm. */
@Service
@RequiredArgsConstructor
public class FieldDrillService {

    private final JdbcTemplate jdbc;
    private final MemberService members;

    @Transactional
    public MyDrillsDto setSharing(UUID farmId, UUID userId, boolean enabled) {
        if (enabled) {
            jdbc.update(
                    "insert into field_drill_shares (farm_id, user_id) values (?, ?)"
                            + " on conflict (farm_id, user_id) do nothing",
                    farmId, userId);
        } else {
            // Cascades delete to field_drill_badges for this (farm_id, user_id).
            jdbc.update("delete from field_drill_shares where farm_id = ? and user_id = ?", farmId, userId);
        }
        return mine(farmId, userId);
    }

    @Transactional
    public MyDrillsDto upsertBadges(UUID farmId, UUID userId, List<BadgeInput> badges) {
        // Validate every timestamp up front so future device times fail closed with 400.
        List<Timestamp> times = badges.stream()
                .map(b -> WorkOrderService.deviceTime(b.lastPractisedAt()))
                .toList();

        // Lock share row first so a badge upload queued before opt-out stores nothing.
        List<UUID> locked = jdbc.queryForList(
                "select user_id from field_drill_shares where farm_id = ? and user_id = ? for update",
                UUID.class, farmId, userId);
        if (locked.isEmpty()) {
            return new MyDrillsDto(false, List.of());
        }

        for (int i = 0; i < badges.size(); i++) {
            BadgeInput b = badges.get(i);
            jdbc.update(
                    "insert into field_drill_badges (farm_id, user_id, drill_id, last_practised_at)"
                            + " values (?, ?, ?, ?)"
                            + " on conflict (farm_id, user_id, drill_id) do update"
                            + " set last_practised_at = greatest(field_drill_badges.last_practised_at, excluded.last_practised_at)",
                    farmId, userId, b.drillId(), times.get(i));
        }
        return mine(farmId, userId);
    }

    public MyDrillsDto mine(UUID farmId, UUID userId) {
        boolean sharing = !jdbc.queryForList(
                "select user_id from field_drill_shares where farm_id = ? and user_id = ?",
                UUID.class, farmId, userId).isEmpty();
        if (!sharing) {
            return new MyDrillsDto(false, List.of());
        }
        List<DrillBadgeDto> badges = jdbc.query(
                "select drill_id, last_practised_at from field_drill_badges"
                        + " where farm_id = ? and user_id = ? order by drill_id",
                (rs, i) -> new DrillBadgeDto(
                        rs.getString("drill_id"),
                        OffsetDateTime.ofInstant(rs.getTimestamp("last_practised_at").toInstant(), ZoneOffset.UTC)),
                farmId, userId);
        return new MyDrillsDto(true, badges);
    }

    public List<MemberReadinessDto> readiness(UUID farmId) {
        Set<UUID> sharingUsers = new HashSet<>(jdbc.queryForList(
                "select user_id from field_drill_shares where farm_id = ?",
                UUID.class, farmId));

        Map<UUID, List<DrillBadgeDto>> byUser = new HashMap<>();
        jdbc.query(
                "select user_id, drill_id, last_practised_at from field_drill_badges"
                        + " where farm_id = ? order by drill_id",
                rs -> {
                    UUID uid = rs.getObject("user_id", UUID.class);
                    byUser.computeIfAbsent(uid, k -> new ArrayList<>()).add(new DrillBadgeDto(
                            rs.getString("drill_id"),
                            OffsetDateTime.ofInstant(rs.getTimestamp("last_practised_at").toInstant(), ZoneOffset.UTC)));
                },
                farmId);

        return members.list(farmId).stream()
                .map(m -> {
                    boolean sharing = sharingUsers.contains(m.userId());
                    List<DrillBadgeDto> badges = sharing
                            ? List.copyOf(byUser.getOrDefault(m.userId(), List.of()))
                            : List.of();
                    return new MemberReadinessDto(m.userId(), m.displayName(), sharing, badges);
                })
                .toList();
    }
}
