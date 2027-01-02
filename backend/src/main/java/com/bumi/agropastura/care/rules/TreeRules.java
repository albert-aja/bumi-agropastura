package com.bumi.agropastura.care.rules;

import com.bumi.agropastura.care.CareCueDto;
import com.bumi.agropastura.care.CueContext;
import com.bumi.agropastura.care.CueRule;
import com.bumi.agropastura.plantation.PlantationService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Care reminders for tree blocks by age: immature (TBM) or mature (TM). The crop comes from the active batches
 * of the block's zones; palm harvest or stand records make it oil palm. A block without a planting year, with
 * two tree crops, or with a crop that has no age bands gets no cue.
 */
@Component
@RequiredArgsConstructor
public class TreeRules implements CueRule {

    private static final String OIL_PALM = "OIL_PALM";

    private final JdbcTemplate jdbc;
    private final PlantationService plantation;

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

    private record Block(UUID id, String name, int plantingYear, String crop) {}

    @Override
    public List<CareCueDto> cues(CueContext ctx) {
        List<Block> blocks = jdbc.query("select b.id, b.name, b.planting_year, c.crop from blocks b join lateral ("
                        + "  select min(code) as crop from ("
                        + "    select cp.code from batches bt"
                        + "      join zones z on z.id = bt.zone_id and z.farm_id = bt.farm_id"
                        + "      join crop_profile_versions v on v.id = bt.crop_profile_version_id"
                        + "      join crop_profiles cp on cp.id = v.crop_profile_id"
                        + "      where z.block_id = b.id and bt.status = 'active' and bt.subarea_key = ''"
                        + "        and cp.category in ('perennial_tree', 'fruit_orchard')"
                        + "    union select 'OIL_PALM' where exists"
                        + "      (select 1 from palm_harvest_entries h where h.block_id = b.id and h.farm_id = b.farm_id)"
                        + "    union select 'OIL_PALM' where exists"
                        + "      (select 1 from plantation_stands s where s.block_id = b.id and s.farm_id = b.farm_id)"
                        + "  ) crops having count(*) = 1) c on true"
                        + " where b.farm_id = ? and b.planting_year is not null and c.crop is not null order by b.name",
                (rs, i) -> new Block(rs.getObject("id", UUID.class), rs.getString("name"),
                        rs.getInt("planting_year"), rs.getString("crop")),
                ctx.farmId());

        LocalDate today = ctx.today();
        Integer horizon = ctx.config().horizonDays();
        int openDays = horizon == null ? 1 : Math.max(horizon, 1);
        List<CareCueDto> out = new ArrayList<>();
        for (Block block : blocks) {
            int age = today.getYear() - block.plantingYear();
            if (age < 0) continue;
            PlantationService.AgeBandRules bands = OIL_PALM.equals(block.crop())
                    ? plantation.resolveOilPalmAgeBands(ctx.farmId())
                    : plantation.resolveAgeBands(ctx.farmId(), block.crop()).orElse(null);
            if (bands == null) continue;
            // a tree turns mature on 1 January
            LocalDate mature = LocalDate.of(block.plantingYear() + bands.immatureMaxYears() + 1, 1, 1);
            if (today.isBefore(mature)) {
                out.add(cue(ctx, "TREE_IMMATURE_CARE", block, age, bands,
                        LocalDate.of(block.plantingYear(), 1, 1), mature));
            }
            if (mature.isBefore(today.plusDays(openDays))) {
                LocalDate open = mature.isAfter(today) ? mature : today;
                out.add(cue(ctx, "TREE_MATURE_CARE", block, Math.max(age, bands.immatureMaxYears() + 1), bands,
                        mature, open.plusDays(openDays)));
            }
        }
        return out;
    }

    private static CareCueDto cue(CueContext ctx, String code, Block block, int age,
                                  PlantationService.AgeBandRules bands, LocalDate from, LocalDate until) {
        return CareCueDto.of(code, "block", block.id(), block.name(), ctx.dayStart(from), ctx.dayStart(until),
                Map.of("cropCode", block.crop(), "ageYears", age,
                        "ageGroup", PlantationService.classifyAgeGroup(age, bands)),
                ctx.config().placeholder());
    }
}
