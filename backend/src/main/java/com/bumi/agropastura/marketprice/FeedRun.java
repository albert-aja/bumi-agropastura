package com.bumi.agropastura.marketprice;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Runs a feed's requests one by one, and stops asking a server that keeps failing. */
class FeedRun {

    private static final int GIVE_UP_AFTER = 5;

    private final List<CommodityPriceFeedAdapter.FeedPrice> prices = new ArrayList<>();
    private int requests;
    private int failures;
    private int failuresInARow;
    private String lastError;

    void request(Supplier<List<CommodityPriceFeedAdapter.FeedPrice>> call) {
        if (failuresInARow >= GIVE_UP_AFTER || Thread.currentThread().isInterrupted()) return;
        requests++;
        try {
            prices.addAll(call.get());
            failuresInARow = 0;
        } catch (RuntimeException e) {
            failures++;
            failuresInARow++;
            lastError = e instanceof IllegalStateException ? e.getMessage() : e.getClass().getSimpleName();
        }
    }

    CommodityPriceFeedAdapter.FetchResult result() {
        return new CommodityPriceFeedAdapter.FetchResult(prices, requests, failures, lastError);
    }
}
