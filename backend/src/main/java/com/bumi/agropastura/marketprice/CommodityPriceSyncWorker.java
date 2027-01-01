package com.bumi.agropastura.marketprice;

import com.bumi.agropastura.ops.WorkerRun;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

/**
 * Pulls government reference prices. Runs with no user context, so it writes as the server:
 * API callers cannot write these tables. A price already stored for a day is never changed.
 */
@Slf4j
@Component
class CommodityPriceSyncWorker {

    private static final ZoneId JAKARTA = ZoneId.of("Asia/Jakarta");

    private final List<CommodityPriceFeedAdapter> adapters;
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final boolean enabled;
    private final List<String> provinces;
    private final int lookbackDays;

    CommodityPriceSyncWorker(List<CommodityPriceFeedAdapter> adapters, JdbcTemplate jdbc, Clock clock,
                             @Value("${bumi.market-prices.sync-enabled:false}") boolean sync,
                             @Value("${bumi.jobs.enabled:true}") boolean jobs,
                             @Value("${bumi.market-prices.provinces:12}") List<String> provinces,
                             @Value("${bumi.market-prices.lookback-days:7}") int lookbackDays) {
        this.adapters = adapters;
        this.jdbc = jdbc;
        this.clock = clock;
        this.enabled = sync && jobs;
        this.provinces = provinces.stream().map(String::trim).toList();
        this.lookbackDays = lookbackDays;
    }

    @Scheduled(initialDelayString = "PT4M", fixedDelayString = "${bumi.market-prices.sync-interval:PT6H}")
    void scheduledSync() {
        if (enabled) sync();
    }

    /** One agency's failure never stops the other. */
    void sync() {
        for (CommodityPriceFeedAdapter adapter : adapters) {
            Instant started = clock.instant();
            int inserted = 0;
            String status;
            String error;
            try {
                LocalDate today = LocalDate.ofInstant(started, JAKARTA);
                CommodityPriceFeedAdapter.FetchResult result =
                        adapter.fetch(provinces, today.minusDays(lookbackDays), today);
                for (CommodityPriceFeedAdapter.FeedPrice price : result.prices()) {
                    inserted += insert(adapter.sourceAgency(), price);
                }
                error = result.lastError();
                status = result.failures() == 0 ? "success"
                        : result.failures() < result.requests() ? "partial" : "failed";
            } catch (RuntimeException e) {
                error = e.getClass().getSimpleName();
                status = "failed";
            }
            if (!"success".equals(status)) {
                WorkerRun.failed(new IllegalStateException(adapter.sourceAgency() + ": " + error));
                log.warn("price sync of {} {}: {}", adapter.sourceAgency(), status, error);
            }
            jdbc.update("insert into commodity_feed_sync_runs (source_agency, started_at, finished_at, status,"
                            + " rows_inserted, last_error) values (?,?,?,?,?,?)",
                    adapter.sourceAgency(), Timestamp.from(started), Timestamp.from(clock.instant()), status,
                    inserted, error);
        }
    }

    private int insert(String agency, CommodityPriceFeedAdapter.FeedPrice p) {
        return jdbc.update("insert into commodity_reference_prices (commodity_code, price_tier, province_code,"
                        + " region_label, price_idr, unit, effective_date, source_agency, source_variant_id, source_ref)"
                        + " values (?,?,?,?,?,?,?,?,?,?) on conflict do nothing",
                p.commodityCode(), p.priceTier(), p.provinceCode(), p.regionLabel(), p.price(), p.unit(), p.date(),
                agency, p.variantId(), p.sourceRef());
    }
}
