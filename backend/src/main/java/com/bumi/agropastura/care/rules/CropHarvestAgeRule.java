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
 * Per zone, the oldest corn or cocoa harvest report inside the look-back. The crop is that of the batch growing in the
 * zone on the harvest day; a zone that grew both gives no cue.
 */
@Component
@RequiredArgsConstructor
public class CropHarvestAgeRule implements CueRule {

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
    public List<CareCueDto> cues(CueContext ctx) {
        Integer lookback = ctx.config().harvestLookbackHours();
        if (lookback == null) return List.of();
        String zone = ctx.zone().getId();
        return jdbc.query("""
                select z.id, z.name, min(cp.code) as crop, min(h.observed_at) as oldest
                  from harvest_reports h
                  join zones z on z.id = h.zone_id and z.farm_id = h.farm_id
                  join batches b on b.farm_id = h.farm_id
                   and ((h.batch_id is not null and b.id = h.batch_id)
                        or (h.batch_id is null and b.zone_id = h.zone_id and b.subarea_key = ''))
                  join crop_profile_versions v on v.id = b.crop_profile_version_id
                  join crop_profiles cp on cp.id = v.crop_profile_id
                 where h.farm_id = ? and not h.voided and h.quantity > 0 and h.observed_at > ?
                   and not exists (select 1 from harvest_reports c where c.corrects_id = h.id)
                   and cp.code in ('CORN', 'COCOA')
                   and b.start_date <= (h.observed_at at time zone ?)::date
                   and (b.end_date is null or b.end_date >= (h.observed_at at time zone ?)::date)
                 group by z.id, z.name
                having count(distinct cp.code) = 1""",
                (rs, n) -> {
                    var at = rs.getTimestamp("oldest").toInstant().atOffset(ZoneOffset.UTC);
                    return HarvestAge.cue(ctx, "CORN".equals(rs.getString("crop")) ? "wet_corn" : "cocoa", "zone",
                            rs.getObject("id", UUID.class), rs.getString("name"), at, "harvestedAt", at.toString(),
                            Map.of());
                },
                ctx.farmId(), Timestamp.from(ctx.now().minus(Duration.ofHours(lookback))), zone, zone);
    }
}
