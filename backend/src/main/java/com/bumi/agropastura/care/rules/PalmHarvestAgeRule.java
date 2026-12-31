package com.bumi.agropastura.care.rules;

import com.bumi.agropastura.care.CareCueDto;
import com.bumi.agropastura.care.CueContext;
import com.bumi.agropastura.care.CueRule;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Per block, the oldest palm harvest entry observed after the last truck load that took fruit from any of its zones.
 * Loads are recorded per zone and are not linked to single entries, so this is not the age of a load.
 */
@Component
@RequiredArgsConstructor
public class PalmHarvestAgeRule implements CueRule {

    private final JdbcTemplate jdbc;

    @Override
    public String module() {
        return "crop_plantation";
    }

    @Override
    public String scope() {
        return "crop";
    }

    @Override
    public List<CareCueDto> cues(CueContext ctx) {
        Integer lookback = ctx.config().harvestLookbackHours();
        if (lookback == null) return List.of();
        return jdbc.query("""
                with loaded as (
                    select z.block_id, max(l.loaded_at) as last_at
                      from current_truck_loads l
                      join truck_load_lines x on x.load_id = l.id
                      join zones z on z.id = x.zone_id and z.farm_id = l.farm_id
                     where l.farm_id = ? and z.block_id is not null
                     group by z.block_id)
                select b.id, b.name, min(h.observed_at) as oldest
                  from palm_harvest_entries h
                  join blocks b on b.id = h.block_id and b.farm_id = h.farm_id
                  left join loaded on loaded.block_id = h.block_id
                 where h.farm_id = ? and not h.voided and h.bunch_count > 0 and h.observed_at > ?
                   and not exists (select 1 from palm_harvest_entries c where c.corrects_id = h.id)
                   and (loaded.last_at is null or h.observed_at > loaded.last_at)
                 group by b.id, b.name""",
                (rs, n) -> {
                    var at = rs.getTimestamp("oldest").toInstant().atOffset(ZoneOffset.UTC);
                    return HarvestAge.cue(ctx, "palm_ffb", "block", rs.getObject("id", UUID.class),
                            rs.getString("name"), at, "harvestedAt", at.toString(), Map.of());
                },
                ctx.farmId(), ctx.farmId(), Timestamp.from(ctx.now().minus(Duration.ofHours(lookback))));
    }
}
