package com.bumi.agropastura.care.rules;

import com.bumi.agropastura.care.CareCueDto;
import com.bumi.agropastura.care.CueContext;
import com.bumi.agropastura.care.CueRule;
import com.bumi.agropastura.dto.CoreOpsDtos.CropStageForecastDto;
import com.bumi.agropastura.dto.CoreOpsDtos.CropStageTimelineDto;
import com.bumi.agropastura.service.CropOpsService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Critical crop stages of active batches. Which stages are critical comes only from the optional
 * {@code critical_stages} key of the batch's crop profile version. A current stage gives a cue; an expected one
 * gives a cue from three days before its forecast date.
 */
@Component
@RequiredArgsConstructor
public class CropStageRules implements CueRule {

    private static final Set<String> KINDS = Set.of("transplanting", "silking", "flowering", "fruit_set");

    /** Days before the forecast date on which the cue starts. */
    private static final int DAYS_AHEAD = 3;

    private final CropOpsService cropOps;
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

    private record Profile(String cropName, Map<String, String> stages) {}

    @Override
    public List<CareCueDto> cues(CueContext ctx) {
        Map<UUID, Profile> profiles = new HashMap<>();
        jdbc.query("select v.id, cp.name, s.key, s.value from crop_profile_versions v"
                        + " join crop_profiles cp on cp.id = v.crop_profile_id"
                        + " cross join lateral jsonb_each_text(case when jsonb_typeof(v.params->'critical_stages')"
                        + " = 'object' then v.params->'critical_stages' else '{}'::jsonb end) s"
                        + " where v.id in (select crop_profile_version_id from batches"
                        + "   where farm_id = ? and status = 'active')",
                rs -> {
                    if (!KINDS.contains(rs.getString("value"))) return;
                    UUID version = rs.getObject("id", UUID.class);
                    String cropName = rs.getString("name");
                    profiles.computeIfAbsent(version, k -> new Profile(cropName, new HashMap<>()))
                            .stages().put(rs.getString("key"), rs.getString("value"));
                },
                ctx.farmId());
        if (profiles.isEmpty()) return List.of();

        LocalDate today = ctx.today();
        Integer horizon = ctx.config().horizonDays();
        int openDays = horizon == null ? 1 : Math.max(horizon, 1);
        List<CareCueDto> out = new ArrayList<>();
        for (CropStageTimelineDto zone : cropOps.activeStageTimelines(ctx.farmId())) {
            Profile profile = profiles.get(zone.cropProfileVersionId());
            if (profile == null) continue;
            String current = profile.stages().get(zone.currentStage());
            if (current != null) {
                LocalDate from = zone.stageUpdatedOn() == null ? zone.batchStartDate() : zone.stageUpdatedOn();
                LocalDate next = zone.upcoming().isEmpty() ? null : zone.upcoming().get(0).expectedOn();
                LocalDate until = next != null && next.isAfter(today) ? next : today.plusDays(openDays);
                if (!from.isAfter(today.plusDays(openDays))) {
                    add(out, ctx, zone, profile, current, zone.currentStage(), null, from, until);
                }
            }
            for (int i = 0; i < zone.upcoming().size(); i++) {
                CropStageForecastDto expected = zone.upcoming().get(i);
                String kind = profile.stages().get(expected.stage());
                if (kind == null) continue;
                LocalDate on = expected.expectedOn();
                LocalDate from = on.minusDays(DAYS_AHEAD);
                // until the stage after it is expected, or for the horizon when that is unknown
                LocalDate until = i + 1 < zone.upcoming().size() ? zone.upcoming().get(i + 1).expectedOn()
                        : on.plusDays(openDays);
                if (from.isAfter(today.plusDays(openDays)) || !until.isAfter(today)) continue;
                add(out, ctx, zone, profile, kind, expected.stage(), on, from, until);
            }
        }
        return out;
    }

    private static void add(List<CareCueDto> out, CueContext ctx, CropStageTimelineDto zone, Profile profile,
                            String kind, String stage, LocalDate expectedOn, LocalDate from, LocalDate until) {
        if (!from.isBefore(until)) return;
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("kind", kind);
        params.put("stage", stage);
        params.put("cropCode", zone.cropCode());
        params.put("cropName", profile.cropName());
        params.put("expectedOn", expectedOn == null ? null : expectedOn.toString());
        var showFrom = ctx.dayStart(from).withOffsetSameInstant(ZoneOffset.UTC);
        // the stage is part of the id: a current and an expected stage can start on the same day
        out.add(new CareCueDto("CRITICAL_STAGE:" + zone.zoneId() + ":" + stage + ":" + showFrom, "CRITICAL_STAGE",
                "zone", zone.zoneId(), zone.zoneName(), showFrom, ctx.dayStart(until), params,
                ctx.config().placeholder()));
    }
}
