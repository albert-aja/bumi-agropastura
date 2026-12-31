package com.bumi.agropastura.procurement;

import com.bumi.agropastura.inventory.MrpForecastDtos.MrpDemandLineDto;
import com.bumi.agropastura.procurement.ProcurementDtos.ScorecardDto;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Delivery flags, purchase suggestions and supplier scorecards, without a database. */
class ProcurementMathTest {

    static final LocalDate TODAY = LocalDate.of(2026, 6, 1);

    static BigDecimal n(String v) {
        return v == null ? null : new BigDecimal(v);
    }

    static GoodsReceiptService.FlagLine line(String ordered, String before, String accepted, String rejected,
                                             boolean expired) {
        return new GoodsReceiptService.FlagLine(n(ordered), n(before), n(accepted), n(rejected), expired);
    }

    @Test
    void deliveryFlags() {
        assertThat(GoodsReceiptService.flags(List.of(line("100", "0", "100", "0", false)), false, false, 1))
                .isEmpty();
        assertThat(GoodsReceiptService.flags(List.of(line("100", "60", "50", "0", false)), false, false, 1))
                .containsExactly("OVER");
        assertThat(GoodsReceiptService.flags(List.of(line("100", "0", "40", "5", true)), true, true, 0))
                .containsExactlyInAnyOrder("SHORT", "REJECTED", "EXPIRED", "NO_PHOTO", "ORDER_CANCELLED",
                        "DUPLICATE_DELIVERY_NOTE");
    }

    static MrpDemandLineDto demand(UUID item, String qty, String stock, LocalDate need) {
        return new MrpDemandLineDto("feed", item, "Feed", "kg", n(qty), n(stock), BigDecimal.ZERO, null, null, need,
                null, "ok", false, List.of());
    }

    static PurchaseSuggestionService.ItemFacts facts(UUID item, String threshold, String available, String incoming,
                                                     Integer lead) {
        return new PurchaseSuggestionService.ItemFacts(item, "Feed", "kg", n(threshold), n(available), n(incoming),
                lead);
    }

    @Test
    void forecastSubtractsStockOnceAndTakesTheLargerGap() {
        UUID item = UUID.randomUUID();
        var out = PurchaseSuggestionService.suggest(List.of(facts(item, "50", "30", "0", 5)),
                List.of(demand(item, "40", "30", TODAY.plusDays(20)), demand(item, "60", "30", TODAY.plusDays(10))));
        assertThat(out).hasSize(1);
        assertThat(out.get(0).suggestedQty()).isEqualByComparingTo("70");
        assertThat(out.get(0).reasons()).containsExactly("LOW_STOCK", "FORECAST");
        assertThat(out.get(0).orderBy()).isEqualTo(TODAY.plusDays(5));
    }

    @Test
    void incomingGoodsReduceTheSuggestionAndNothingIsSuggestedWithoutAGap() {
        UUID item = UUID.randomUUID();
        assertThat(PurchaseSuggestionService.suggest(List.of(facts(item, "50", "30", "20", null)), List.of()))
                .isEmpty();
        assertThat(PurchaseSuggestionService.suggest(List.of(facts(item, null, "0", "0", null)), List.of()))
                .isEmpty();
        var partly = PurchaseSuggestionService.suggest(List.of(facts(item, "50", "30", "5", null)), List.of());
        assertThat(partly.get(0).suggestedQty()).isEqualByComparingTo("15");
        assertThat(partly.get(0).orderBy()).isNull();
    }

    static SupplierScorecardService.OrderFacts order(String status, int leadDays, String expectedIn,
                                                     String ordered, String accepted) {
        LocalDate day = TODAY.minusDays(40);
        LocalDate delivered = leadDays < 0 ? null : day.plusDays(leadDays);
        return new SupplierScorecardService.OrderFacts(status, day,
                expectedIn == null ? null : day.plusDays(Long.parseLong(expectedIn)), delivered, delivered,
                List.of(new SupplierScorecardService.FillLine(n(ordered), n(accepted))), delivered == null ? 0 : 1, 0);
    }

    static ScorecardDto score(SupplierScorecardService.OrderFacts... orders) {
        return SupplierScorecardService.score(UUID.randomUUID(), "S", List.of(orders), TODAY);
    }

    @Test
    void scorecardMeasures() {
        ScorecardDto card = score(order("fulfilled", 3, "5", "100", "120"), order("fulfilled", 5, "5", "100", "60"),
                order("fulfilled", 10, "5", "100", "100"), order("cancelled", 1, "5", "100", "0"));
        assertThat(card.finishedOrders()).isEqualTo(3);
        assertThat(card.enoughData()).isTrue();
        assertThat(card.medianLeadDays()).isEqualTo(5);
        assertThat(card.onTimePct()).isEqualByComparingTo("66.7");
        assertThat(card.fillPct()).isEqualByComparingTo("86.7");
    }

    @Test
    void overdueCountsAsLateAndOrdersWithoutADateAreLeftOut() {
        ScorecardDto card = score(order("fulfilled", 3, "5", "10", "10"), order("fulfilled", 6, null, "10", "10"),
                order("confirmed", -1, "5", "10", "0"));
        assertThat(card.enoughData()).isFalse();
        assertThat(card.onTimeSample()).isEqualTo(2);
        assertThat(card.onTimePct()).isEqualByComparingTo("50.0");
        assertThat(card.overdueOpenOrders()).isEqualTo(1);
        assertThat(card.medianLeadDays()).isEqualTo(5);
        assertThat(score().fillPct()).isNull();
        assertThat(new ArrayList<>(List.of(score())).get(0).medianLeadDays()).isNull();
    }
}
