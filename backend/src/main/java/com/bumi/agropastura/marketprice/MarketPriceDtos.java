package com.bumi.agropastura.marketprice;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class MarketPriceDtos {

    /** Every field but the commodity code is null when no government price covers the commodity. */
    public record CommodityBenchmarkDto(String commodityCode, BigDecimal priceIdr, String unit, String priceTier,
                                        String provinceCode, String regionLabel, Boolean isNationalFallback,
                                        String sourceAgency, LocalDate effectiveDate, Boolean isStale) {}

    public record CommoditySyncHealthDto(String sourceAgency, String status, Instant finishedAt, int rowsInserted) {}

    public record CommodityBenchmarksDto(LocalDate asOf, String farmProvinceCode,
                                         List<CommodityBenchmarkDto> benchmarks,
                                         List<CommoditySyncHealthDto> syncHealth) {}

    private MarketPriceDtos() {}
}
