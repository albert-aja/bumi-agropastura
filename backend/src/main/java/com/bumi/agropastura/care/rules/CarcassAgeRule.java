package com.bumi.agropastura.care.rules;

import com.bumi.agropastura.care.CareCueDto;
import com.bumi.agropastura.care.CueContext;
import com.bumi.agropastura.care.CueRule;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Per carcass lot, the time since its slaughter or packing date. Only a date is stored, so the cue carries
 * {@code harvestedOn} and clients show days, never hours.
 */
@Component
@RequiredArgsConstructor
public class CarcassAgeRule implements CueRule {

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
        Integer lookback = ctx.config().harvestLookbackHours();
        if (lookback == null) return List.of();
        return jdbc.query("""
                select c.trace_lot_id, t.lot_code, c.slaughtered_or_packed_on
                  from cold_chain_lots c
                  join trace_lots t on t.id = c.trace_lot_id
                  join product_profile_versions v on v.id = c.product_profile_version_id
                  join product_profiles p on p.id = v.product_profile_id
                 where c.farm_id = ? and p.category = 'meat' and c.slaughtered_or_packed_on >= ?""",
                (rs, n) -> {
                    LocalDate on = rs.getObject("slaughtered_or_packed_on", LocalDate.class);
                    UUID lot = rs.getObject("trace_lot_id", UUID.class);
                    return HarvestAge.cue(ctx, "carcass", "lot", lot, rs.getString("lot_code"), ctx.dayStart(on),
                            "harvestedOn", on.toString(), Map.of("traceLotId", lot.toString()));
                },
                ctx.farmId(), ctx.today().minusDays(lookback / 24 + 1L));
    }
}
