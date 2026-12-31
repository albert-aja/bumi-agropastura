package com.bumi.agropastura.service;

import com.bumi.agropastura.dto.FarmBenchmarkDtos.FarmBenchmarkDto;
import com.bumi.agropastura.dto.FarmBenchmarkDtos.FarmBenchmarkRowDto;
import com.bumi.agropastura.dto.FarmBenchmarkDtos.FarmBenchmarkTrendsDto;
import com.bumi.agropastura.dto.FarmBenchmarkDtos.FarmTrendBucketDto;
import com.bumi.agropastura.entity.Farm;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementCreator;
import org.springframework.jdbc.core.RowMapper;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class FarmBenchmarkServiceTest {

    private static Farm farm(String code) {
        Farm f = new Farm();
        f.setId(UUID.randomUUID());
        f.setCode(code);
        f.setName("Farm " + code);
        return f;
    }

    @Test
    void benchmarkExecutesSingleSqlQueryRegardlessOfFarmCount() {
        AtomicInteger queryCount = new AtomicInteger();
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.query(any(PreparedStatementCreator.class), any(RowMapper.class))).thenAnswer(inv -> {
            queryCount.incrementAndGet();
            return List.of();
        });

        FarmBenchmarkDao dao = new FarmBenchmarkDao(jdbc, Clock.fixed(Instant.parse("2026-12-30T01:00:00Z"), ZoneOffset.UTC));
        FarmBenchmarkService service = new FarmBenchmarkService(dao);
        LocalDate asOf = LocalDate.of(2026, 12, 30);

        List<Farm> twoFarms = IntStream.range(0, 2).mapToObj(i -> farm("F" + i)).toList();
        queryCount.set(0);
        service.benchmark(twoFarms, asOf);
        int queriesFor2 = queryCount.get();

        List<Farm> thirtyFarms = IntStream.range(0, 30).mapToObj(i -> farm("F" + i)).toList();
        queryCount.set(0);
        service.benchmark(thirtyFarms, asOf);
        int queriesFor30 = queryCount.get();

        assertEquals(1, queriesFor2, "2 farms must execute exactly 1 set-based SQL query");
        assertEquals(queriesFor2, queriesFor30, "30 farms must execute the exact same SQL count as 2 farms");
    }

    @Test
    void trendsExecutesSingleSqlQueryRegardlessOfFarmCount() {
        AtomicInteger queryCount = new AtomicInteger();
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.query(any(PreparedStatementCreator.class), any(RowMapper.class))).thenAnswer(inv -> {
            queryCount.incrementAndGet();
            return List.of();
        });

        FarmBenchmarkDao dao = new FarmBenchmarkDao(jdbc, Clock.fixed(Instant.parse("2026-12-30T01:00:00Z"), ZoneOffset.UTC));
        FarmBenchmarkService service = new FarmBenchmarkService(dao);
        LocalDate to = LocalDate.of(2026, 12, 30);

        List<Farm> twoFarms = IntStream.range(0, 2).mapToObj(i -> farm("F" + i)).toList();
        List<Farm> thirtyFarms = IntStream.range(0, 30).mapToObj(i -> farm("F" + i)).toList();

        queryCount.set(0);
        service.trends(twoFarms, "weekly", 12, to);
        int weekly2 = queryCount.get();

        queryCount.set(0);
        service.trends(thirtyFarms, "seasonal", 24, to);
        int seasonal30 = queryCount.get();

        assertEquals(1, weekly2);
        assertEquals(weekly2, seasonal30);
    }

    @Test
    void benchmarkUsesCurrentClockInstantMinus24hForTodaySilenceCutoff() throws Exception {
        Instant fixedNow = Instant.parse("2026-12-30T01:00:00Z"); // 08:00 WIB
        Instant expectedCutoff = fixedNow.minusSeconds(24 * 3600);
        Timestamp[] capturedCutoff = new Timestamp[1];

        Connection conn = mock(Connection.class);
        PreparedStatement ps = mock(PreparedStatement.class);
        when(conn.prepareStatement(anyString())).thenReturn(ps);
        when(conn.createArrayOf(anyString(), any())).thenReturn(null);
        doAnswer(inv -> {
            capturedCutoff[0] = inv.getArgument(1);
            return null;
        }).when(ps).setTimestamp(eq(7), any(Timestamp.class));

        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.query(any(PreparedStatementCreator.class), any(RowMapper.class))).thenAnswer(inv -> {
            PreparedStatementCreator psc = inv.getArgument(0);
            psc.createPreparedStatement(conn);
            return List.of();
        });

        FarmBenchmarkDao dao = new FarmBenchmarkDao(jdbc, Clock.fixed(fixedNow, ZoneOffset.UTC));
        dao.queryBenchmark(List.of(farm("F1").getId()), LocalDate.of(2026, 12, 30));

        assertNotNull(capturedCutoff[0]);
        assertEquals(Timestamp.from(expectedCutoff), capturedCutoff[0]);
    }

    @Test
    void emptyAccessibleFarmsSkipsDatabaseAndReturnsEmpty() {
        FarmBenchmarkDao dao = mock(FarmBenchmarkDao.class);
        FarmBenchmarkService service = new FarmBenchmarkService(dao);

        FarmBenchmarkDto bench = service.benchmark(List.of(), LocalDate.of(2026, 12, 30));
        assertEquals(0, bench.farmCount());
        assertTrue(bench.farms().isEmpty());

        FarmBenchmarkTrendsDto trends = service.trends(List.of(), "weekly", 12, LocalDate.of(2026, 12, 30));
        assertEquals("weekly", trends.granularity());
        assertEquals(12, trends.weeks());
        assertTrue(trends.series().isEmpty());

        verifyNoInteractions(dao);
    }

    @Test
    void nullSafePercentageAndGranularityValidation() {
        assertNull(FarmBenchmarkDao.pct(0, 0));
        assertNull(FarmBenchmarkDao.pct(5, 0));
        assertEquals(new BigDecimal("25.00"), FarmBenchmarkDao.pct(1, 4));
        assertEquals("weekly", FarmBenchmarkService.normalizeGranularity(null));
        assertEquals("weekly", FarmBenchmarkService.normalizeGranularity("WEEKLY"));
        assertEquals("seasonal", FarmBenchmarkService.normalizeGranularity("seasonal"));
        assertThrows(IllegalArgumentException.class, () -> FarmBenchmarkService.normalizeGranularity("daily"));
        assertEquals(12, FarmBenchmarkService.clampWeeks(null));
        assertEquals(1, FarmBenchmarkService.clampWeeks(0));
        assertEquals(104, FarmBenchmarkService.clampWeeks(999));
    }

    @Test
    void benchmarkAndTrendsPreserveNullsAndDeduplicateFarmIds() {
        FarmBenchmarkDao dao = mock(FarmBenchmarkDao.class);
        Farm f1 = farm("A");
        UUID id1 = f1.getId();
        LocalDate asOf = LocalDate.of(2026, 12, 30);

        FarmBenchmarkRowDto row = new FarmBenchmarkRowDto(id1, "A", "Farm A", 0, null, 0, null, null, null, null);
        when(dao.queryBenchmark(List.of(id1), asOf)).thenReturn(List.of(row));

        FarmBenchmarkService service = new FarmBenchmarkService(dao);
        FarmBenchmarkDto result = service.benchmark(List.of(f1, f1), asOf);
        assertEquals(1, result.farmCount());
        assertNull(result.farms().get(0).alertsPer100Ha());
        assertNull(result.farms().get(0).waterStressPct());
        assertNull(result.farms().get(0).sensorStalenessPct());
        assertNull(result.farms().get(0).completenessPct());

        FarmTrendBucketDto bucket = new FarmTrendBucketDto(
                id1, "A", "Farm A", asOf.minusDays(6), asOf, "2026-12-24", null, null, null, null);
        when(dao.queryTrends(eq(List.of(id1)), eq("weekly"), any(LocalDate.class), eq(asOf)))
                .thenReturn(List.of(bucket));
        FarmBenchmarkTrendsDto t = service.trends(List.of(f1), "weekly", 12, asOf);
        assertEquals(1, t.series().size());
        assertNull(t.series().get(0).alertsPer100Ha());
    }
}
