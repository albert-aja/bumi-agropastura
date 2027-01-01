package com.bumi.agropastura.marketprice;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

@Configuration
class MarketPriceConfig {

    private static final Duration READ_TIMEOUT = Duration.ofSeconds(15);

    @Bean
    CommodityPriceFeedAdapter pihpsBiAdapter(
            @Value("${bumi.market-prices.pihps.base-url:https://www.bi.go.id/hargapangan}") String baseUrl) {
        return new PihpsBiAdapter(baseUrl, READ_TIMEOUT);
    }

    @Bean
    CommodityPriceFeedAdapter sp2kpAdapter(
            @Value("${bumi.market-prices.sp2kp.base-url:https://api-sp2kp.kemendag.go.id}") String baseUrl) {
        return new Sp2kpAdapter(baseUrl, READ_TIMEOUT);
    }
}
