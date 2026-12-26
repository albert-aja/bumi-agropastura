package com.bumi.agropastura.events;

import com.bumi.agropastura.platform.NutrientRecalcService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.UUID;

/** A fertilizer credit is a soil input: the zones it was split over get their nutrient balance recalculated. */
@Component
@RequiredArgsConstructor
public class FertilizerCreditNutrientHandler implements DomainEventHandler {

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
        record Allocation(UUID zoneId, LocalDate date) {}
        jdbc.query("select zone_id, credit_date from fertilizer_credit_zone_allocations where credit_id = ? "
                        + "and farm_id = ? order by zone_id",
                        (rs, i) -> new Allocation(rs.getObject("zone_id", UUID.class),
                                rs.getObject("credit_date", LocalDate.class)), credit, event.farmId())
                .forEach(a -> recalc.lateInput(event.farmId(), a.zoneId(), a.date()));
    }
}
