package com.bumi.agropastura.care.rules;

import com.bumi.agropastura.care.CareCueDto;
import com.bumi.agropastura.care.CueContext;
import com.bumi.agropastura.care.CueRule;
import com.bumi.agropastura.livestock.LivestockDtos.BreedingEventDto;
import com.bumi.agropastura.livestock.LivestockMath;
import com.bumi.agropastura.livestock.MotherCareMath.MotherState;
import com.bumi.agropastura.livestock.MotherCareReader;
import com.bumi.agropastura.settings.RuntimeCalcConfig;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Dated reminders for one dam: heat check, expected birth, dry-off, weaning and re-breeding. A date that depends on
 * an unrecorded fact or an unset profile trait gives no cue.
 */
@Component
@RequiredArgsConstructor
public class MotherRules implements CueRule {

    private static final int LEAD_DAYS = 3;
    private static final int TRAIL_DAYS = 7;
    private static final int BIRTH_LEAD_DAYS = 14;

    private final MotherCareReader mothers;
    private final JdbcTemplate jdbc;

    @Override
    public String module() {
        return "livestock";
    }

    @Override
    public String scope() {
        return "livestock";
    }

    @Override
    public List<CareCueDto> cues(CueContext ctx) {
        LocalDate today = ctx.today();
        Map<UUID, MotherCareReader.Dam> dams = mothers.dams(ctx.farmId(), today, null);
        if (dams.isEmpty()) return List.of();
        int dueGrace = RuntimeCalcConfig.parseLivestockCalendar(
                        RuntimeCalcConfig.forFarm(jdbc, "livestock.calendar", today, ctx.farmId()).orElse(null))
                .dueOverdueGraceDays();
        List<CareCueDto> out = new ArrayList<>();

        // the same rules as the breeding calendar, so a cue and a calendar date cannot disagree
        List<LivestockMath.MatingFact> matings = dams.values().stream()
                .map(MotherCareReader.Dam::mating)
                .filter(m -> m != null)
                .sorted(Comparator.comparing(LivestockMath.MatingFact::bredOn).reversed())
                .toList();
        Integer heatLead = ctx.config().heatCheckSoonDays();
        for (BreedingEventDto e : LivestockMath.breedingCalendar(matings, today, TRAIL_DAYS, dueGrace)) {
            MotherCareReader.Dam dam = dams.get(e.damId());
            if ("due".equals(e.kind())) {
                // still shown on the last day of the overdue grace period
                add(out, ctx, "BIRTH_DUE", dam, e.date(), BIRTH_LEAD_DAYS, dueGrace + 1);
            } else if (heatLead != null) {
                add(out, ctx, "HEAT_CHECK_DUE", dam, e.date(), heatLead, TRAIL_DAYS);
            }
        }

        for (MotherCareReader.Dam dam : dams.values()) {
            MotherState state = dam.state(today);
            add(out, ctx, "DRY_OFF_DUE", dam, state.dryOffOn(), LEAD_DAYS, TRAIL_DAYS);
            add(out, ctx, "WEANING_DUE", dam, state.weanOn(), LEAD_DAYS, TRAIL_DAYS);
            boolean bredAgain = dam.mating() != null && dam.lastBirthOn() != null
                    && dam.mating().bredOn().isAfter(dam.lastBirthOn());
            if (!bredAgain) {
                add(out, ctx, "REBREED_DUE", dam, state.nextBreedingOn(), LEAD_DAYS, TRAIL_DAYS);
            }
        }
        return out;
    }

    private static void add(List<CareCueDto> out, CueContext ctx, String code, MotherCareReader.Dam dam,
                            LocalDate date, int lead, int trail) {
        if (date == null) return;
        out.add(CareCueDto.of(code, "animal", dam.id(), dam.tag(),
                ctx.dayStart(date.minusDays(lead)), ctx.dayStart(date.plusDays(trail)),
                Map.of("date", date.toString(), "tag", dam.tag(), "groupId", dam.groupId().toString()),
                ctx.config().placeholder()));
    }
}
