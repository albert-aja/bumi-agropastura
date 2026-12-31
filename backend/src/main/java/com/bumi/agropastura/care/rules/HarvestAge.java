package com.bumi.agropastura.care.rules;

import com.bumi.agropastura.care.CareCueDto;
import com.bumi.agropastura.care.CueContext;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The {@code SINCE_HARVEST} cue shared by the four harvest-age rules. It lasts {@code harvest_lookback_hours} from the
 * harvest. An unset target stays null: the elapsed time then shows without a judgement.
 */
final class HarvestAge {

    static final String CODE = "SINCE_HARVEST";

    private HarvestAge() {
    }

    /**
     * @param timeKey {@code harvestedAt} for a time, {@code harvestedOn} for a date
     * @param extra   further params, for example the lot's id
     */
    static CareCueDto cue(CueContext ctx, String commodity, String subjectType, UUID subjectId, String label,
                          OffsetDateTime from, String timeKey, String timeValue, Map<String, Object> extra) {
        Integer target = ctx.config().harvestTargetHours(commodity);
        Map<String, Object> params = new LinkedHashMap<>(extra);
        params.put("commodity", commodity);
        params.put(timeKey, timeValue);
        params.put("targetHours", target);
        return CareCueDto.of(CODE, subjectType, subjectId, label, from,
                from.plus(Duration.ofHours(ctx.config().harvestLookbackHours())), params,
                target != null && ctx.config().placeholder());
    }
}
