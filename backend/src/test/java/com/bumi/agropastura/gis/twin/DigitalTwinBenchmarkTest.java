package com.bumi.agropastura.gis.twin;

import com.bumi.agropastura.gis.dto.GisDtos.DigitalTwinBenchmarkDto;
import com.bumi.agropastura.gis.dto.GisDtos.DigitalTwinBenchmarkFarmDto;
import com.bumi.agropastura.gis.dto.GisDtos.DigitalTwinStateDto;
import com.bumi.agropastura.gis.dto.GisDtos.DigitalTwinZoneDto;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class DigitalTwinBenchmarkTest {

    private static final LocalDate AS_OF = LocalDate.of(2026, 3, 1);

    private static DigitalTwinZoneDto zone(BigDecimal areaM2, BigDecimal gisAreaM2, String waterStatus,
                                           String satQuality, BigDecimal ndvi, String band) {
        return new DigitalTwinZoneDto(
                UUID.randomUUID(), "Z", "Z", "B-1",
                areaM2, gisAreaM2, UUID.randomUUID(), 1,
                BigDecimal.valueOf(107.6), BigDecimal.valueOf(-6.9), null,
                "CORN", "growing", "active",
                null, AS_OF, waterStatus, null, null, null, null, null, null, null, null,
                0, true, 1,
                null, null, null, null, null,
                AS_OF, satQuality, ndvi, null, null, null,
                0, band);
    }

    private static DigitalTwinStateDto state(UUID farmId, String code, int connected, int flora, int alerts,
                                             Map<String, Long> bands, List<DigitalTwinZoneDto> zones) {
        return new DigitalTwinStateDto(farmId, code, "Farm " + code, 32748, AS_OF,
                zones.size(), zones.size(), 0, connected, flora, 0, 0, alerts, 0,
                bands, List.of(), zones);
    }

    private static BigDecimal bd(String s) {
        return new BigDecimal(s);
    }

    private static void assertNum(String expected, BigDecimal actual) {
        assertNotNull(actual, "expected " + expected + " but was null");
        assertEquals(0, bd(expected).compareTo(actual), "expected " + expected + " but was " + actual);
    }

    @Test
    void kpis_computeSharesAreaNdviAlertsAndCoverage() {
        UUID f = UUID.randomUUID();
        var zones = List.of(
                zone(bd("10000"), bd("20000"), "STRESS", "valid", bd("0.6"), "attention"),      // gis area wins
                zone(bd("5000"), null, "OK", "partial_cloud", bd("0.3"), "optimal"),           // falls back to areaM2
                zone(bd("5000"), bd("5000"), null, "cloudy_masked", bd("0.9"), "watch"),       // invalid satellite -> ignored
                zone(null, null, "CRITICAL", null, null, "attention"));                         // no area at all
        Map<String, Long> bands = new LinkedHashMap<>();
        bands.put("attention", 2L);
        bands.put("optimal", 1L);
        bands.put("watch", 1L);
        var k = DigitalTwinBenchmark.kpis(state(f, "A", 3, 1, 3, bands, zones));

        assertNum("4", k.get("zones"));
        assertNum("3.00", k.get("mappedAreaHa"));            // 20000 + 5000 + 5000 m2
        assertEquals(2, k.get("mappedAreaHa").scale());
        assertNum("0.5000", k.get("attentionShare"));
        assertEquals(4, k.get("attentionShare").scale());
        assertNum("0.2500", k.get("watchShare"));
        assertNum("0.2500", k.get("optimalShare"));
        assertNum("0.0000", k.get("noDataShare"));            // band absent but zones exist -> real zero
        assertNum("0.6667", k.get("waterStressShare"));       // 2 of 3 zones with a water status
        assertNum("0.450", k.get("meanNdvi"));                // (0.6 + 0.3) / 2, cloudy excluded
        assertEquals(3, k.get("meanNdvi").scale());
        assertNum("100.00", k.get("alertsPer100Ha"));        // 3 alerts / 3 ha * 100
        assertNum("0.7500", k.get("hydraulicCoverage"));
        assertNum("0.2500", k.get("floraCoverage"));
        assertEquals(DigitalTwinBenchmark.KPI_ORDER, new ArrayList<>(k.keySet()));
    }

    @Test
    void kpis_areNullNeverZeroWhenDenominatorIsZeroOrInputsMissing() {
        // a farm with zero zones
        var empty = DigitalTwinBenchmark.kpis(state(UUID.randomUUID(), "E", 0, 0, 0, Map.of(), List.of()));
        assertNum("0", empty.get("zones"));
        for (String kpi : List.of("mappedAreaHa", "attentionShare", "watchShare", "optimalShare", "noDataShare",
                "waterStressShare", "meanNdvi", "alertsPer100Ha", "hydraulicCoverage", "floraCoverage")) {
            assertTrue(empty.containsKey(kpi), "key present: " + kpi);
            assertNull(empty.get(kpi), kpi + " must be null on zero zones");
        }

        // zones exist but no area, no water status, no valid satellite
        var zones = List.of(zone(null, null, null, "cloudy_masked", bd("0.8"), "no_data"),
                zone(null, null, null, null, null, "no_data"));
        var k = DigitalTwinBenchmark.kpis(state(UUID.randomUUID(), "N", 0, 0, 2, Map.of("no_data", 2L), zones));
        assertNull(k.get("mappedAreaHa"));
        assertNull(k.get("alertsPer100Ha"));
        assertNull(k.get("waterStressShare"));
        assertNull(k.get("meanNdvi"));
        assertNum("1.0000", k.get("noDataShare"));
        assertNum("0.0000", k.get("hydraulicCoverage"));
    }

    @Test
    void median_usesNonNullValuesOnly() {
        assertNull(DigitalTwinBenchmark.median(Arrays.asList(null, null), 4));
        assertNum("0.3000", DigitalTwinBenchmark.median(Arrays.asList(bd("0.5"), null, bd("0.1"), bd("0.3")), 4));
        assertNum("0.2000", DigitalTwinBenchmark.median(Arrays.asList(bd("0.1"), bd("0.3")), 4));
        assertEquals(4, DigitalTwinBenchmark.median(List.of(bd("0.1"), bd("0.3")), 4).scale());
    }

    @Test
    void rank_competitionRankingWithTiesAndNullsUnranked() {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID(), c = UUID.randomUUID(), d = UUID.randomUUID();
        Map<UUID, BigDecimal> values = new LinkedHashMap<>();
        values.put(a, bd("0.10"));
        values.put(b, bd("0.10"));
        values.put(c, bd("0.30"));
        values.put(d, null);

        Map<UUID, Integer> lower = DigitalTwinBenchmark.rank(values, "lower");
        assertEquals(1, lower.get(a));
        assertEquals(1, lower.get(b));
        assertEquals(3, lower.get(c));
        assertNull(lower.get(d));

        Map<UUID, Integer> higher = DigitalTwinBenchmark.rank(values, "higher");
        assertEquals(2, higher.get(a));
        assertEquals(2, higher.get(b));
        assertEquals(1, higher.get(c));
        assertNull(higher.get(d));

        Map<UUID, Integer> info = DigitalTwinBenchmark.rank(values, "info");
        assertTrue(info.values().stream().allMatch(Objects::isNull));
    }

    @Test
    void build_assemblesMediansRanksAndReferenceFlag() {
        UUID ref = UUID.randomUUID(), peer = UUID.randomUUID();
        var refState = state(ref, "B-REF", 2, 2, 0, Map.of("optimal", 2L), List.of(
                zone(bd("10000"), null, "OK", "valid", bd("0.8"), "optimal"),
                zone(bd("10000"), null, "OK", "valid", bd("0.6"), "optimal")));
        var peerState = state(peer, "A-PEER", 1, 0, 1, Map.of("attention", 1L, "no_data", 1L), List.of(
                zone(bd("10000"), null, "STRESS", "valid", bd("0.4"), "attention"),
                zone(bd("10000"), null, null, null, null, "no_data")));

        DigitalTwinBenchmarkDto dto = DigitalTwinBenchmark.build(ref, AS_OF, List.of(refState, peerState));

        assertEquals(ref, dto.referenceFarmId());
        assertEquals(AS_OF, dto.asOfDate());
        assertEquals(DigitalTwinBenchmark.KPI_ORDER, dto.kpiOrder());
        assertEquals("info", dto.kpiDirection().get("zones"));
        assertEquals("info", dto.kpiDirection().get("mappedAreaHa"));
        assertEquals("higher", dto.kpiDirection().get("meanNdvi"));
        assertEquals("lower", dto.kpiDirection().get("alertsPer100Ha"));
        assertEquals(DigitalTwinBenchmark.KPI_ORDER.size(), dto.kpiDirection().size());

        // farms sorted by code, reference flagged
        assertEquals(List.of("A-PEER", "B-REF"), dto.farms().stream().map(DigitalTwinBenchmarkFarmDto::farmCode).toList());
        DigitalTwinBenchmarkFarmDto r = dto.farms().stream().filter(DigitalTwinBenchmarkFarmDto::reference).findFirst().orElseThrow();
        DigitalTwinBenchmarkFarmDto p = dto.farms().stream().filter(x -> !x.reference()).findFirst().orElseThrow();
        assertEquals(ref, r.farmId());
        assertEquals("Farm B-REF", r.farmName());

        // medians
        assertNum("0.550", dto.medians().get("meanNdvi"));          // median(0.700, 0.400)
        assertEquals(3, dto.medians().get("meanNdvi").scale());
        assertNum("2.00", dto.medians().get("mappedAreaHa"));
        assertNum("2", dto.medians().get("zones"));
        assertNum("25.00", dto.medians().get("alertsPer100Ha"));    // median(0.00, 50.00)
        assertEquals(DigitalTwinBenchmark.KPI_ORDER, new ArrayList<>(dto.medians().keySet()));

        // ranks: info KPIs unranked; lower-is-better and higher-is-better directions
        assertNull(r.ranks().get("zones"));
        assertNull(r.ranks().get("mappedAreaHa"));
        assertEquals(1, r.ranks().get("attentionShare"));
        assertEquals(2, p.ranks().get("attentionShare"));
        assertEquals(1, r.ranks().get("meanNdvi"));
        assertEquals(2, p.ranks().get("meanNdvi"));
        assertEquals(1, r.ranks().get("alertsPer100Ha"));           // 0 alerts is a real zero, best
        assertEquals(1, r.ranks().get("waterStressShare"));
        assertEquals(2, p.ranks().get("waterStressShare"));
        assertTrue(r.ranks().containsKey("zones"));
        assertNum("0.0000", r.kpis().get("attentionShare"));
    }

    @Test
    void build_nullKpiGetsNoRankAndIsExcludedFromMedian() {
        UUID ref = UUID.randomUUID(), peer = UUID.randomUUID();
        var refState = state(ref, "R", 1, 1, 0, Map.of("optimal", 1L), List.of(
                zone(bd("10000"), null, "OK", "valid", bd("0.8"), "optimal")));
        var peerState = state(peer, "P", 0, 0, 0, Map.of(), List.of());
        DigitalTwinBenchmarkDto dto = DigitalTwinBenchmark.build(ref, AS_OF, List.of(refState, peerState));
        DigitalTwinBenchmarkFarmDto p = dto.farms().stream().filter(x -> !x.reference()).findFirst().orElseThrow();
        assertNull(p.kpis().get("meanNdvi"));
        assertNull(p.ranks().get("meanNdvi"));
        assertNum("0.800", dto.medians().get("meanNdvi"));
        assertNum("0.5", dto.medians().get("zones"));                // zones 1 and 0
    }

    @Test
    void selectFarms_capsAtMaxWithReferenceFirstThenFarmCode() {
        UUID ref = UUID.randomUUID();
        Map<UUID, String> codes = new LinkedHashMap<>();
        codes.put(ref, "ZZ-REF");                               // sorts last by code but is always kept
        for (int i = 30; i >= 1; i--) codes.put(UUID.randomUUID(), "F%02d".formatted(i));

        List<UUID> picked = DigitalTwinBenchmark.selectFarms(ref, codes, DigitalTwinBenchmark.MAX_FARMS);
        assertEquals(25, DigitalTwinBenchmark.MAX_FARMS);
        assertEquals(25, picked.size());
        assertEquals(ref, picked.get(0));
        assertEquals(25, new HashSet<>(picked).size());
        List<String> pickedCodes = picked.subList(1, picked.size()).stream().map(codes::get).toList();
        List<String> expected = new ArrayList<>();
        for (int i = 1; i <= 24; i++) expected.add("F%02d".formatted(i));
        assertEquals(expected, pickedCodes);

        // reference not in the map is still included; under the cap nothing is dropped
        Map<UUID, String> small = new LinkedHashMap<>();
        UUID a = UUID.randomUUID();
        small.put(a, "A");
        assertEquals(List.of(ref, a), DigitalTwinBenchmark.selectFarms(ref, small, 25));
    }

    @Test
    void build_reportsTruncationAgainstTotalFarms() {
        UUID ref = UUID.randomUUID();
        var refState = state(ref, "R", 0, 0, 0, Map.of(), List.of());
        DigitalTwinBenchmarkDto capped = DigitalTwinBenchmark.build(ref, AS_OF, List.of(refState), 31);
        assertTrue(capped.truncated());
        assertEquals(31, capped.totalPeerFarms());
        DigitalTwinBenchmarkDto full = DigitalTwinBenchmark.build(ref, AS_OF, List.of(refState));
        assertFalse(full.truncated());
        assertEquals(1, full.totalPeerFarms());
    }
}
