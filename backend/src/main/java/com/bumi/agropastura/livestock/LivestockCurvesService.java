package com.bumi.agropastura.livestock;

import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.livestock.LivestockCurvesMath.DailyOutputSample;
import com.bumi.agropastura.livestock.LivestockDtos.PaddockRestDto;
import com.bumi.agropastura.livestock.LivestockDtos.ProductionCurveDto;
import com.bumi.agropastura.livestock.LivestockDtos.TargetWeightPlanDto;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.service.HerdEventService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Read-only service for milk/egg curves, target-weight sale planning, and paddock rest days. */
@Service
@RequiredArgsConstructor
public class LivestockCurvesService {

    private final JdbcTemplate jdbc;
    private final FarmMapper farms;

    private LocalDate farmToday(UUID farmId) {
        Farm farm = farms.selectById(farmId);
        ZoneId tz = (farm != null && farm.getTimezone() != null && !farm.getTimezone().isBlank())
                ? ZoneId.of(farm.getTimezone())
                : ZoneId.of("Asia/Jakarta");
        return LocalDate.now(tz);
    }

    private record GroupHeader(UUID id, String code, String species, int headCount) {
    }

    private GroupHeader requireGroup(UUID farmId, UUID groupId) {
        List<GroupHeader> rows = jdbc.query(
                "select g.id, g.code, g.species, " + HerdEventService.HEAD_COUNT + " as head_count"
                        + " from animal_groups g where g.id = ? and g.farm_id = ?",
                (rs, i) -> new GroupHeader(
                        rs.getObject("id", UUID.class),
                        rs.getString("code"),
                        rs.getString("species"),
                        rs.getInt("head_count")),
                groupId, farmId);
        if (rows.isEmpty()) {
            throw new AccessDeniedException("access denied");
        }
        return rows.get(0);
    }

    public ProductionCurveDto productionCurve(UUID farmId, UUID groupId, String product, int days, LocalDate requestedAsOf) {
        GroupHeader g = requireGroup(farmId, groupId);
        String normalized = "egg".equalsIgnoreCase(product) ? "egg" : "milk";
        LocalDate asOf = requestedAsOf != null ? requestedAsOf : farmToday(farmId);
        int windowDays = Math.max(4, Math.min(days, 90));
        LocalDate start = asOf.minusDays(windowDays - 1L);

        List<DailyOutputSample> samples = jdbc.query(
                "select (observed_at at time zone coalesce(f.timezone, 'Asia/Jakarta'))::date as log_date,"
                        + " sum(le.quantity) as total_qty"
                        + " from livestock_events le"
                        + " join farms f on f.id = le.farm_id"
                        + " where le.farm_id = ? and le.group_id = ?"
                        + " and le.event_type = 'output' and le.product = ?"
                        + " and le.quantity is not null"
                        + " and (le.observed_at at time zone coalesce(f.timezone, 'Asia/Jakarta'))::date between ? and ?"
                        + " group by log_date"
                        + " order by log_date",
                (rs, i) -> new DailyOutputSample(
                        rs.getObject("log_date", LocalDate.class),
                        rs.getBigDecimal("total_qty")),
                farmId, groupId, normalized, Date.valueOf(start), Date.valueOf(asOf));

        return LivestockCurvesMath.evaluateProductionCurve(
                farmId, g.id(), g.code(), normalized, g.headCount(),
                samples, asOf, windowDays, LivestockCurvesMath.DEFAULT_DROP_THRESHOLD_PCT);
    }

    public TargetWeightPlanDto salePlan(UUID farmId, UUID groupId, BigDecimal targetWeightKg, LocalDate requestedAsOf) {
        GroupHeader g = requireGroup(farmId, groupId);
        LocalDate asOf = requestedAsOf != null ? requestedAsOf : farmToday(farmId);

        List<WeighingDay> days = jdbc.query(
                "select (le.observed_at at time zone coalesce(f.timezone, 'Asia/Jakarta'))::date as weighed_on,"
                        + " sum(le.quantity) as total_kg, sum(le.head) as total_head"
                        + " from livestock_events le"
                        + " join farms f on f.id = le.farm_id"
                        + " where le.farm_id = ? and le.group_id = ?"
                        + " and le.event_type = 'weighing'"
                        + " and le.quantity is not null and le.head is not null and le.head > 0"
                        + " group by weighed_on"
                        + " order by weighed_on",
                (rs, i) -> new WeighingDay(
                        rs.getObject("weighed_on", LocalDate.class),
                        rs.getBigDecimal("total_kg").divide(
                                BigDecimal.valueOf(rs.getInt("total_head")), 4, RoundingMode.HALF_UP)),
                farmId, groupId);

        WeighingDay first = days.isEmpty() ? null : days.get(0);
        WeighingDay last = days.isEmpty() ? null : days.get(days.size() - 1);

        return LivestockCurvesMath.projectSaleDate(
                g.id(), g.code(), g.species(),
                first != null ? first.on() : null,
                first != null ? first.avgKg() : null,
                last != null ? last.on() : null,
                last != null ? last.avgKg() : null,
                targetWeightKg,
                asOf);
    }

    public List<PaddockRestDto> paddockRest(UUID farmId, LocalDate requestedAsOf) {
        LocalDate asOf = requestedAsOf != null ? requestedAsOf : farmToday(farmId);
        List<PaddockRestDto> rows = jdbc.query(
                "select b.id, b.code, b.name, b.rest_target_days,"
                        + " exists (select 1 from lvs_grazing og where og.farm_id = b.farm_id"
                        + "         and og.block_id = b.id and og.exited_on is null) as occupied,"
                        + " lg.exited_on as last_exited_on,"
                        + " coalesce(lg.rest_target_days, b.rest_target_days) as effective_rest_target,"
                        + " lg.residual_forage_kg_dm_ha"
                        + " from blocks b"
                        + " left join lateral ("
                        + "   select g.exited_on, g.rest_target_days, g.residual_forage_kg_dm_ha"
                        + "   from lvs_grazing g"
                        + "   where g.farm_id = b.farm_id and g.block_id = b.id and g.exited_on is not null"
                        + "   order by g.exited_on desc, g.created_at desc"
                        + "   limit 1"
                        + " ) lg on true"
                        + " where b.farm_id = ?"
                        + " order by b.code",
                (rs, i) -> LivestockCurvesMath.computePaddockRest(
                        rs.getObject("id", UUID.class),
                        rs.getString("code"),
                        rs.getString("name"),
                        rs.getObject("last_exited_on", LocalDate.class),
                        (Integer) rs.getObject("effective_rest_target"),
                        rs.getBigDecimal("residual_forage_kg_dm_ha"),
                        rs.getBoolean("occupied"),
                        asOf),
                farmId);
        return LivestockCurvesMath.sortPaddockRest(rows);
    }

    private record WeighingDay(LocalDate on, BigDecimal avgKg) {
    }
}
