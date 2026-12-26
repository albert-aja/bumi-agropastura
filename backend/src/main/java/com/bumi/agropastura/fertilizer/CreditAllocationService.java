package com.bumi.agropastura.fertilizer;

import com.bumi.agropastura.engine.modules.flora.NutrientUnitConverter;
import com.bumi.agropastura.fertilizer.entity.NutrientCredit;
import com.bumi.agropastura.service.AlertService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * What a posted fertilizer credit means for soil: oxide P and K of the batch's ingredients become elemental, and the
 * block's credit is split over the zones active at posting, once, proportionally to their area.
 */
@Service
@RequiredArgsConstructor
public class CreditAllocationService {

    public static final String UNALLOCATED = "UNALLOCATED_FERTILIZER_CREDIT";

    private final JdbcTemplate jdbc;
    private final AlertService alerts;

    private record ZoneShare(UUID id, BigDecimal area) {}

    /** Elemental and as-entered P and K mass of a batch's ingredients. */
    public record Basis(BigDecimal pElemental, BigDecimal p, BigDecimal kElemental, BigDecimal k) {
        /** {@code kg} of P as entered, as elemental P. */
        public BigDecimal elementalP(BigDecimal kg) {
            return convert(kg, pElemental, p);
        }

        public BigDecimal elementalK(BigDecimal kg) {
            return convert(kg, kElemental, k);
        }

        private static BigDecimal convert(BigDecimal kg, BigDecimal elemental, BigDecimal entered) {
            return entered.signum() == 0 ? kg.setScale(4, RoundingMode.HALF_UP)
                    : kg.multiply(elemental).divide(entered, 4, RoundingMode.HALF_UP);
        }
    }

    public Basis elementalBasis(UUID batchId) {
        return jdbc.queryForObject("""
                select coalesce(sum(quantity * p_pct * case pk_basis when 'oxide' then ?::numeric else 1 end), 0),
                       coalesce(sum(quantity * p_pct), 0),
                       coalesce(sum(quantity * k_pct * case pk_basis when 'oxide' then ?::numeric else 1 end), 0),
                       coalesce(sum(quantity * k_pct), 0)
                from fertilizer_bom_lines where batch_id = ?""",
                (rs, i) -> new Basis(rs.getBigDecimal(1), rs.getBigDecimal(2), rs.getBigDecimal(3), rs.getBigDecimal(4)),
                BigDecimal.valueOf(NutrientUnitConverter.P_PER_P2O5), BigDecimal.valueOf(NutrientUnitConverter.K_PER_K2O),
                batchId);
    }

    /** Call in the transaction that inserts the credit. */
    public void allocate(NutrientCredit c) {
        List<ZoneShare> zones = jdbc.query("select id, area_m2 from zones where farm_id = ? and block_id = ? "
                        + "and is_active and area_m2 > 0 order by id",
                (rs, i) -> new ZoneShare(rs.getObject("id", UUID.class), rs.getBigDecimal("area_m2")),
                c.getFarmId(), c.getBlockId());
        if (zones.isEmpty()) {
            // a system alert of no calculation run: nothing ever auto-resolves it
            alerts.raiseSystemAlert(c.getFarmId(), null, c.getId() + ":" + UNALLOCATED, UNALLOCATED, "WARNING",
                    "A fertilizer credit of " + c.getCreditDate() + " went to a block without an active zone: it is not "
                            + "counted in any soil nutrient balance.",
                    Map.of("creditId", c.getId().toString(), "blockId", c.getBlockId().toString(),
                            "nKg", c.getNKg(), "pKg", c.getPKg(), "kKg", c.getKKg()), c.getCreditDate());
            return;
        }
        BigDecimal total = zones.stream().map(ZoneShare::area).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal[] left = {BigDecimal.ONE, c.getNKg(), c.getPKg(), c.getKKg()};
        for (int i = 0; i < zones.size(); i++) {
            ZoneShare z = zones.get(i);
            BigDecimal fraction = z.area().divide(total, 10, RoundingMode.HALF_UP);
            // the last zone takes what rounding left, so the parts add up to the credit exactly
            BigDecimal[] part = i == zones.size() - 1 ? left.clone() : new BigDecimal[]{fraction,
                    share(c.getNKg(), fraction), share(c.getPKg(), fraction), share(c.getKKg(), fraction)};
            for (int j = 0; j < left.length; j++) left[j] = left[j].subtract(part[j]);
            jdbc.update("insert into fertilizer_credit_zone_allocations (farm_id, credit_id, zone_id, credit_date, "
                            + "allocation_fraction, allocated_n_kg, allocated_p_kg, allocated_k_kg) "
                            + "values (?,?,?,?,?,?,?,?)", c.getFarmId(), c.getId(), z.id(), c.getCreditDate(),
                    part[0], part[1].max(BigDecimal.ZERO), part[2].max(BigDecimal.ZERO), part[3].max(BigDecimal.ZERO));
        }
    }

    private static BigDecimal share(BigDecimal kg, BigDecimal fraction) {
        return kg.multiply(fraction).setScale(4, RoundingMode.DOWN);
    }
}
