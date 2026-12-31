package com.bumi.agropastura.care.rules;

import com.bumi.agropastura.care.CareCueDto;
import com.bumi.agropastura.care.CueContext;
import com.bumi.agropastura.care.CueRule;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Re-entry cues from recorded crop treatments. A zone gets at most one cue of each code. A re-entry interval
 * of zero gives no cue.
 */
@Component
@RequiredArgsConstructor
public class SprayRules implements CueRule {

    private static final String REENTRY = "REENTRY_CAUTION";
    private static final String NO_REENTRY = "RECENT_SPRAY_NO_REENTRY";

    private final JdbcTemplate jdbc;

    @Override
    public String module() {
        return "crop_plantation";
    }

    @Override
    public List<String> modules() {
        return List.of("crop_plantation", "horticulture_hydroponics");
    }

    @Override
    public String scope() {
        return "crop";
    }

    @Override
    public String family() {
        return "spray";
    }

    private record Spray(UUID zoneId, String zoneName, String product, OffsetDateTime appliedAt,
                         OffsetDateTime until) {}

    /** The sprays of one zone that are still running: the earliest start, and the spray that ends last. */
    private record Window(OffsetDateTime from, Spray last) {
        Window add(Spray s) {
            return new Window(s.appliedAt().isBefore(from) ? s.appliedAt() : from,
                    s.until().isAfter(last.until()) ? s : last);
        }
    }

    @Override
    public List<CareCueDto> cues(CueContext ctx) {
        Integer recentHours = ctx.config().recentSprayHours();
        OffsetDateTime now = ctx.now().atOffset(ZoneOffset.UTC);
        // With no configured hours, the cutoff is "now", so no untimed spray is still running.
        Timestamp untimedSince = Timestamp.from(ctx.now().minus(Duration.ofHours(recentHours == null ? 0 : recentHours)));

        Map<UUID, Window> timed = new LinkedHashMap<>();
        Map<UUID, Window> untimed = new LinkedHashMap<>();
        jdbc.query("select t.zone_id, z.name, t.product_name, t.applied_at, t.rei_hours, t.reentry_allowed_at"
                        + " from crop_treatments t join zones z on z.id = t.zone_id and z.farm_id = t.farm_id"
                        + " where t.farm_id = ? and (t.reentry_allowed_at > ?"
                        + " or (t.rei_hours is null and t.reentry_allowed_at is null and t.applied_at > ?))"
                        + " order by t.applied_at",
                rs -> {
                    OffsetDateTime appliedAt = rs.getTimestamp("applied_at").toInstant().atOffset(ZoneOffset.UTC);
                    Timestamp allowed = rs.getTimestamp("reentry_allowed_at");
                    java.math.BigDecimal reiHours = rs.getBigDecimal("rei_hours");
                    if (reiHours != null && reiHours.signum() == 0) return;
                    if (allowed == null && recentHours == null) return;
                    OffsetDateTime until = allowed != null
                            ? allowed.toInstant().atOffset(ZoneOffset.UTC)
                            : appliedAt.plusHours(recentHours);
                    if (!until.isAfter(now)) return;
                    Spray s = new Spray(rs.getObject("zone_id", UUID.class), rs.getString("name"),
                            rs.getString("product_name"), appliedAt, until);
                    (allowed != null ? timed : untimed).merge(s.zoneId(), new Window(appliedAt, s),
                            (window, ignored) -> window.add(s));
                },
                ctx.farmId(), Timestamp.from(ctx.now()), untimedSince);

        List<CareCueDto> out = new ArrayList<>();
        timed.values().forEach(w -> out.add(cue(REENTRY, w,
                Map.of("product", w.last().product(), "reentryAllowedAt", w.last().until().toString()), false)));
        untimed.values().forEach(w -> out.add(cue(NO_REENTRY, w,
                Map.of("product", w.last().product(), "appliedAt", w.last().appliedAt().toString()),
                ctx.config().placeholder())));
        return out;
    }

    private static CareCueDto cue(String code, Window w, Map<String, Object> params, boolean placeholder) {
        return CareCueDto.of(code, "zone", w.last().zoneId(), w.last().zoneName(), w.from(), w.last().until(),
                params, placeholder);
    }
}
