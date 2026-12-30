package com.bumi.agropastura.controller;

import com.bumi.agropastura.dto.FarmBenchmarkDtos.FarmBenchmarkDto;
import com.bumi.agropastura.dto.FarmBenchmarkDtos.FarmBenchmarkTrendsDto;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.service.FarmBenchmarkService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Cross-farm read-only benchmark and trend endpoints scoped strictly to farms the caller can access.
 * Uses set-based SQL aggregation so estates with &gt;25 farms execute in constant database round-trips.
 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class FarmBenchmarkController {

    private final FarmAccessGuard guard;
    private final FarmBenchmarkService benchmark;

    @GetMapping("/farms/benchmark")
    public FarmBenchmarkDto farmsBenchmark(Authentication auth,
                                           @RequestParam(required = false) LocalDate asOf) {
        UUID userId = FarmAccessGuard.userId(auth);
        List<Farm> accessible = guard.accessibleFarms(userId);
        return benchmark.benchmark(accessible, asOf);
    }

    @GetMapping("/farms/benchmark/trends")
    public FarmBenchmarkTrendsDto farmsBenchmarkTrends(Authentication auth,
                                                       @RequestParam(defaultValue = "weekly") String granularity,
                                                       @RequestParam(defaultValue = "12") Integer weeks,
                                                       @RequestParam(required = false) LocalDate to) {
        UUID userId = FarmAccessGuard.userId(auth);
        List<Farm> accessible = guard.accessibleFarms(userId);
        return benchmark.trends(accessible, granularity, weeks, to);
    }
}
