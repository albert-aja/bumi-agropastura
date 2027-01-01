package com.bumi.agropastura.marketprice;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Read-only advisory prices. Nothing here feeds costing, inventory, income or quotes. */
@Service
public class MarketPriceService {

    private static final int STALE_AFTER_DAYS = 7;

    private record FarmRegion(String provinceCode, boolean halal, String timezone) {}

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public MarketPriceService(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** Per commodity and tier, the farm's province price, or the national one when the province has none. */
    public MarketPriceDtos.CommodityBenchmarksDto benchmarks(UUID farmId, String commodityCode, String priceTier,
                                                             LocalDate asOf) {
        FarmRegion farm = jdbc.queryForObject(
                "select province_code, halal_designated, timezone from farms where id = ?",
                (rs, i) -> new FarmRegion(rs.getString(1), rs.getBoolean(2), rs.getString(3)), farmId);
        LocalDate day = asOf != null ? asOf : LocalDate.now(clock.withZone(ZoneId.of(farm.timezone())));
        String province = farm.provinceCode() != null ? farm.provinceCode() : Provinces.NATIONAL;

        StringBuilder sql = new StringBuilder("select distinct on (commodity_code, price_tier) commodity_code,"
                + " price_idr, unit, price_tier, province_code, region_label, source_agency, effective_date"
                + " from commodity_reference_prices where province_code in (?, 'NATIONAL')"
                + " and effective_date <= ? and age_band_years is null");
        List<Object> args = new ArrayList<>(List.of(province, day));
        // variant 103 is SP2KP pork
        if (farm.halal()) sql.append(" and not (source_agency = 'kemendag_sp2kp' and source_variant_id = '103')");
        if (commodityCode != null) {
            sql.append(" and commodity_code = ?");
            args.add(commodityCode);
        }
        if (priceTier != null) {
            sql.append(" and price_tier = ?");
            args.add(priceTier);
        }
        sql.append(" order by commodity_code, price_tier, (province_code = 'NATIONAL'), effective_date desc,"
                + " fetched_at desc");

        List<MarketPriceDtos.CommodityBenchmarkDto> found = jdbc.query(sql.toString(), (rs, i) -> {
            LocalDate effective = rs.getObject("effective_date", LocalDate.class);
            String region = rs.getString("province_code");
            return new MarketPriceDtos.CommodityBenchmarkDto(rs.getString("commodity_code"),
                    rs.getBigDecimal("price_idr"), rs.getString("unit"), rs.getString("price_tier"), region,
                    rs.getString("region_label"), Provinces.NATIONAL.equals(region),
                    rs.getString("source_agency"), effective, effective.isBefore(day.minusDays(STALE_AFTER_DAYS)));
        }, args.toArray());
        if (found.isEmpty() && commodityCode != null) {
            found = List.of(new MarketPriceDtos.CommodityBenchmarkDto(commodityCode, null, null, null, null, null,
                    null, null, null, null));
        }

        List<MarketPriceDtos.CommoditySyncHealthDto> health = jdbc.query(
                "select distinct on (source_agency) source_agency, status, finished_at, rows_inserted"
                        + " from commodity_feed_sync_runs order by source_agency, finished_at desc",
                (rs, i) -> {
                    Timestamp finished = rs.getTimestamp("finished_at");
                    return new MarketPriceDtos.CommoditySyncHealthDto(rs.getString("source_agency"),
                            rs.getString("status"), finished.toInstant(), rs.getInt("rows_inserted"));
                });
        return new MarketPriceDtos.CommodityBenchmarksDto(day, farm.provinceCode(), found, health);
    }
}
