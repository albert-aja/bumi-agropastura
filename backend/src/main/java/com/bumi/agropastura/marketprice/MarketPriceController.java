package com.bumi.agropastura.marketprice;

import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class MarketPriceController {

    private final FarmAccessGuard guard;
    private final MarketPriceService prices;

    @GetMapping("/farms/{farmId}/reference-prices/benchmarks")
    public MarketPriceDtos.CommodityBenchmarksDto benchmarks(
            Authentication auth, @PathVariable UUID farmId,
            @RequestParam(required = false) String commodityCode,
            @RequestParam(required = false) String priceTier,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
        guard.require(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR);
        return prices.benchmarks(farmId, commodityCode, priceTier, asOf);
    }
}
