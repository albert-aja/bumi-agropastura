package com.bumi.agropastura.service;

import com.bumi.agropastura.dto.FarmBenchmarkDtos.FarmBenchmarkDto;
import com.bumi.agropastura.dto.FarmBenchmarkDtos.FarmBenchmarkRowDto;
import com.bumi.agropastura.dto.FarmBenchmarkDtos.FarmBenchmarkTrendsDto;
import com.bumi.agropastura.dto.FarmBenchmarkDtos.FarmTrendBucketDto;
import com.bumi.agropastura.entity.Farm;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Multi-farm benchmark and trend service.
 * Enforces caller-scoped farm list and constant SQL round-trips regardless of farm count (&gt;25 farms).
 */
@Service
@RequiredArgsConstructor
public class FarmBenchmarkService {

    public static final int DEFAULT_WEEKS = 12;
    public static final int MIN_WEEKS = 1;
    public static final int MAX_WEEKS = 104;

    private final FarmBenchmarkDao dao;

    private static ZoneId defaultZone(List<Farm> farms) {
        if (farms != null) {
            for (Farm f : farms) {
                if (f != null && f.getTimezone() != null && !f.getTimezone().isBlank()) {
                    return ZoneId.of(f.getTimezone().trim());
                }
            }
        }
        return ZoneId.of("Asia/Jakarta");
    }

    public FarmBenchmarkDto benchmark(List<Farm> accessibleFarms, LocalDate requestedAsOf) {
        LocalDate asOfDate = requestedAsOf != null ? requestedAsOf : LocalDate.now(defaultZone(accessibleFarms));
        List<UUID> farmIds = accessibleFarms == null ? List.of() : accessibleFarms.stream()
                .map(Farm::getId)
                .distinct()
                .toList();
        if (farmIds.isEmpty()) {
            return new FarmBenchmarkDto(asOfDate, 0, List.of());
        }
        List<FarmBenchmarkRowDto> rows = dao.queryBenchmark(farmIds, asOfDate);
        return new FarmBenchmarkDto(asOfDate, rows.size(), rows);
    }

    public FarmBenchmarkTrendsDto trends(List<Farm> accessibleFarms, String rawGranularity, Integer requestedWeeks,
                                         LocalDate requestedToDate) {
        String granularity = normalizeGranularity(rawGranularity);
        int weeks = clampWeeks(requestedWeeks);
        LocalDate toDate = requestedToDate != null ? requestedToDate : LocalDate.now(defaultZone(accessibleFarms));
        LocalDate fromDate = toDate.minusWeeks(weeks).plusDays(1);

        List<UUID> farmIds = accessibleFarms == null ? List.of() : accessibleFarms.stream()
                .map(Farm::getId)
                .distinct()
                .toList();
        if (farmIds.isEmpty()) {
            return new FarmBenchmarkTrendsDto(granularity, weeks, fromDate, toDate, List.of());
        }
        List<FarmTrendBucketDto> series = dao.queryTrends(farmIds, granularity, fromDate, toDate);
        return new FarmBenchmarkTrendsDto(granularity, weeks, fromDate, toDate, series);
    }

    public static String normalizeGranularity(String raw) {
        if (raw == null || raw.isBlank()) return "weekly";
        String lower = raw.trim().toLowerCase(Locale.ROOT);
        if ("weekly".equals(lower) || "seasonal".equals(lower)) return lower;
        throw new IllegalArgumentException("granularity must be 'weekly' or 'seasonal'");
    }

    public static int clampWeeks(Integer weeks) {
        if (weeks == null) return DEFAULT_WEEKS;
        return Math.max(MIN_WEEKS, Math.min(MAX_WEEKS, weeks));
    }
}
