package com.bumi.agropastura.events;

import com.bumi.agropastura.platform.NutrientRecalcService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** A fertilizer credit is a soil input: active zones of its block get their nutrient balance recalculated. */
@Component
@RequiredArgsConstructor
public class FertilizerCreditNutrientHandler implements DomainEventHandler {

    private record CreditRow(UUID blockId, LocalDate date, BigDecimal nKg, BigDecimal pKg, BigDecimal kKg) {}

    private final JdbcTemplate jdbc;
    private final NutrientRecalcService recalc;

    @Override
    public String consumerKey() {
        return "flora.npk.fertilizer-credit";
    }

    @Override
    public boolean handles(String eventType) {
        return DomainEventPublisher.FERTILIZER_CREDIT_POSTED.equals(eventType);
    }

    @Override
    public void handle(DomainEvent event) {
        UUID credit = UUID.fromString(String.valueOf(event.payload().get("creditId")));
        CreditRow row = jdbc.query(
                        "select block_id, credit_date, n_kg, p_kg, k_kg "
                                + "from fertilizer_nutrient_credits where id = ? and farm_id = ?",
                        (rs, i) -> new CreditRow(rs.getObject("block_id", UUID.class),
                                rs.getObject("credit_date", LocalDate.class),
                                rs.getBigDecimal("n_kg"), rs.getBigDecimal("p_kg"), rs.getBigDecimal("k_kg")),
                        credit, event.farmId())
                .stream().findFirst().orElse(null);
        if (row == null) return;
        int queued = recalc.lateBlockInput(event.farmId(), row.blockId(), row.date());
        if (queued == 0) {
            recalc.warnUnallocated(event.farmId(), credit.toString(), row.blockId(),
                    row.nKg(), row.pKg(), row.kKg(), row.date(), "creditId");
        }
    }
}
