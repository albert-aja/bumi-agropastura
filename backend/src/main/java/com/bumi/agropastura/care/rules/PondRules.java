package com.bumi.agropastura.care.rules;

import com.bumi.agropastura.aquaculture.PondWaterStatusService;
import com.bumi.agropastura.care.CareCueDto;
import com.bumi.agropastura.care.CueContext;
import com.bumi.agropastura.care.CueRule;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Asks for a pond water check before feeding while a recent reading is outside the limits of its cohorts. */
@Component
@RequiredArgsConstructor
public class PondRules implements CueRule {

    private final PondWaterStatusService water;
    private final JdbcTemplate jdbc;

    @Override
    public String module() {
        return "aquaculture";
    }

    @Override
    public String scope() {
        return "aquaculture";
    }

    @Override
    public List<CareCueDto> cues(CueContext ctx) {
        var statuses = water.statuses(ctx.farmId(), ctx.now());
        if (statuses.isEmpty()) return List.of();
        Map<UUID, String> codes = new HashMap<>();
        jdbc.query("select id, code from water_units where farm_id = ?",
                rs -> { codes.put(rs.getObject("id", UUID.class), rs.getString("code")); },
                ctx.farmId());

        List<CareCueDto> out = new ArrayList<>();
        statuses.forEach((unit, status) -> out.add(CareCueDto.of("POND_WATER_CHECK", "water_unit", unit,
                codes.get(unit), status.readingAt(),
                status.readingAt().plus(PondWaterStatusService.FRESH_WINDOW),
                Map.of("reasons", status.reasons(), "readingAt", status.readingAt().toString()), false)));
        return out;
    }
}
