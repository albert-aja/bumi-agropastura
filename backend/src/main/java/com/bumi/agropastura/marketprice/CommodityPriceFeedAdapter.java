package com.bumi.agropastura.marketprice;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** One government price source. Implementations never throw: failed requests are counted in the result. */
public interface CommodityPriceFeedAdapter {

    String sourceAgency();

    FetchResult fetch(List<String> provinceCodes, LocalDate from, LocalDate to);

    record FeedPrice(String commodityCode, String priceTier, String provinceCode, String regionLabel, BigDecimal price,
                     String unit, LocalDate date, String variantId, String sourceRef) {}

    record FetchResult(List<FeedPrice> prices, int requests, int failures, String lastError) {}
}
