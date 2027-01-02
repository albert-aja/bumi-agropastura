# Performance review, 2027-01-02

Scope: the Java backend (769 files) was scanned for database calls inside loops, and the hot spots were read by hand. Web and phone code were only scanned for requests inside loops. No timings were measured; query counts below come from reading the code.

Excluded: the parasite cue N+1 (`ParasiteControlService`). The end-to-end test session has already fixed it in its own worktree, so it was not re-checked here.

## 1. Executive summary

| # | Issue | Impact | Fixed |
|---|---|---|---|
| 1 | Stock count list runs queries per count and per line | High | Yes |
| 2 | Season comparison computes the same margin summary twice per farm; what-if runs two expense queries per farm | Medium | Yes |
| 3 | Shared space cost looks up each layer label separately | Medium | Yes |
| 4 | Upload completion loads the whole file to hash it | Low | Yes |
| 5 | Web pages send two requests per zone | Medium | Yes |
| 6 | Feed ration window queries once per day of the window | Low to medium | Yes, except the dam read |

## 2. Issue breakdown

### 1. Stock count list (High)
* **Location:** `StockCountService.list`, `get`.
* **Problem:** `list` calls `get` for up to 100 counts. Each `get` runs a header query, a postings query, a lines query, two queries per line (book quantity and lot cost) and a not-counted query. With 100 counts of 20 lines that is about 4,400 queries.
* **Fix:** load headers, lines, postings, bin ledger totals and lot costs each once for all counts, then join them in memory. At most 5 queries for any size.

### 2. Company analytics (Medium)
* **Location:** `CompanyAnalyticsService.seasonComparison`, `whatIf`.
* **Problem:** `seasonComparison` calls `marginSummary` for season B inside `farmSeasonMetrics` and again just to read the currency. `whatIf` runs two expense queries per farm.
* **Fix:** return the currency with the metrics; load both expense categories for all farms in one grouped query. `marginSummary` itself still runs once per farm and season.

### 3. Shared space layer labels (Medium)
* **Location:** `SharedSpaceCostService.computeSplit`, `loadLayerDtos`, `resolveSubjectLabel`.
* **Problem:** one label query per layer.
* **Fix:** join the label tables in the layer query. The other per-layer query (`resolveBasis`) and the per-rule pool cost query remain.

### 4. Upload hashing (Low)
* **Location:** `AttachmentService`, completion of a local upload.
* **Problem:** `Files.readAllBytes` holds up to 10 MB per concurrent upload.
* **Fix:** hash through a stream.

### 5. Per-zone requests in the web app (Medium)
* **Location:** `IncompleteQueue.tsx`, `DailyAndComparison.tsx`, `OperationsPages.tsx`.
* **Problem:** one `currentReading` or `zoneSnapshots` request for every zone.
* **Fix:** two new routes, `GET /farms/{farmId}/readings/{date}` and `GET /farms/{farmId}/snapshots?limit=`, each answered by one query with the same access rules as the per-zone routes. The per-zone routes stay. Deploy the server before the web app.
* **Not changed:** `App.tsx` and `DailyInputForm.tsx` ask for one zone only.

### 6. Feed ration window (Low to medium)
* **Location:** `FaunaRationService.prepare`.
* **Problem:** plan, head count, pen and heat queries for each day of the window.
* **Fix:** plans, head counts, pens and heat results are each loaded once for the whole window. The provenance records are the same.
* **Not changed:** with pregnancy or lactation factors on (module version 3), the dams are still read once per day, because that read depends on the day.

Smaller items left alone: `InventoryService.items` has no pagination, and the paddock alarm sweep works one alert at a time (it locks each animal on purpose).

## 3. Refactored code

The complete changed files are on branch `perf/review-fixes`. The change is below.

```diff
diff --git a/backend/src/main/java/com/bumi/agropastura/company/CompanyAnalyticsService.java b/backend/src/main/java/com/bumi/agropastura/company/CompanyAnalyticsService.java
index 07d2f1d6..46123159 100644
--- a/backend/src/main/java/com/bumi/agropastura/company/CompanyAnalyticsService.java
+++ b/backend/src/main/java/com/bumi/agropastura/company/CompanyAnalyticsService.java
@@ -223,12 +223,10 @@ public class CompanyAnalyticsService {
         boolean aInc = !agEnabled, bInc = !agEnabled;
 
         for (Farm f : farms) {
-            SeasonMetricsDto ma = farmSeasonMetrics(f.getId(), orgId, agEnabled, aFrom, aTo);
-            SeasonMetricsDto mb = farmSeasonMetrics(f.getId(), orgId, agEnabled, bFrom, bTo);
-            if (agEnabled) {
-                FinanceMarginSummaryDto ms = finance.marginSummary(f.getId(), orgId, bFrom, bTo);
-                currency = ms.currency();
-            }
+            SeasonMetricsDto ma = farmSeasonMetrics(f.getId(), orgId, agEnabled, aFrom, aTo).metrics();
+            FarmSeason seasonB = farmSeasonMetrics(f.getId(), orgId, agEnabled, bFrom, bTo);
+            SeasonMetricsDto mb = seasonB.metrics();
+            if (seasonB.currency() != null) currency = seasonB.currency();
             aLots += ma.lotCount();
             bLots += mb.lotCount();
             aYield = aYield.add(nz(ma.yieldKg()));
@@ -257,19 +255,24 @@ public class CompanyAnalyticsService {
                 rows);
     }
 
-    private SeasonMetricsDto farmSeasonMetrics(UUID farmId, UUID orgId, boolean agEnabled, LocalDate from, LocalDate to) {
+    /** {@code currency} is null when ag_business is off and no margin summary was computed. */
+    private record FarmSeason(SeasonMetricsDto metrics, String currency) {}
+
+    private FarmSeason farmSeasonMetrics(UUID farmId, UUID orgId, boolean agEnabled, LocalDate from, LocalDate to) {
         Map<String, Object> lotStats = jdbc.queryForMap("""
                 select count(*) as n, coalesce(sum(weight_kg), 0) as kg
-                  from trace_lots
-                 where farm_id = ? and voided_at is null and harvested_on between ? and ?
+                from trace_lots
+                where farm_id = ? and voided_at is null and harvested_on between ? and ?
                 """, farmId, Date.valueOf(from), Date.valueOf(to));
         int lots = ((Number) lotStats.get("n")).intValue();
         BigDecimal kg = scale2((BigDecimal) lotStats.get("kg"));
         if (!agEnabled) {
-            return buildMetrics(from, to, lots, kg, null, null, true);
+            return new FarmSeason(buildMetrics(from, to, lots, kg, null, null, true), null);
         }
         FinanceMarginSummaryDto ms = finance.marginSummary(farmId, orgId, from, to);
-        return buildMetrics(from, to, lots, kg, ms.totalIncomeIdr(), ms.knownTotalCostIdr(), ms.incomplete());
+        return new FarmSeason(
+                buildMetrics(from, to, lots, kg, ms.totalIncomeIdr(), ms.knownTotalCostIdr(), ms.incomplete()),
+                ms.currency());
     }
 
     private SeasonMetricsDto buildMetrics(LocalDate from, LocalDate to, int lotCount, BigDecimal yieldKg,
@@ -296,6 +299,8 @@ public class CompanyAnalyticsService {
         boolean incomplete = false;
         LinkedHashSet<String> reasons = new LinkedHashSet<>();
 
+        Map<UUID, Map<String, BigDecimal>> expenses = expensesByFarm(farms, req.from(), req.to());
+
         for (Farm f : farms) {
             FinanceMarginSummaryDto ms = finance.marginSummary(f.getId(), orgId, req.from(), req.to());
             currency = ms.currency();
@@ -305,8 +310,9 @@ public class CompanyAnalyticsService {
                 reasons.addAll(ms.missingReasons());
             }
 
-            BigDecimal waterExp = sumExpenseByCategory(f.getId(), req.from(), req.to(), "utilities");
-            BigDecimal feedExp = sumExpenseByCategory(f.getId(), req.from(), req.to(), "feed");
+            Map<String, BigDecimal> own = expenses.getOrDefault(f.getId(), Map.of());
+            BigDecimal waterExp = own.getOrDefault("utilities", BigDecimal.ZERO);
+            BigDecimal feedExp = own.getOrDefault("feed", BigDecimal.ZERO);
             BigDecimal otherExp = nz(ms.knownTotalCostIdr()).subtract(waterExp).subtract(feedExp);
             if (otherExp.signum() < 0) otherExp = BigDecimal.ZERO;
 
@@ -328,13 +334,23 @@ public class CompanyAnalyticsService {
                 calc.incomeDelta(), calc.knownCostDelta(), calc.marginDelta());
     }
 
-    private BigDecimal sumExpenseByCategory(UUID farmId, LocalDate from, LocalDate to, String category) {
-        BigDecimal val = jdbc.queryForObject("""
-                select coalesce(sum(amount_idr), 0)
-                  from current_farm_expenses
-                 where farm_id = ? and expense_date between ? and ? and category = ?
-                """, BigDecimal.class, farmId, Date.valueOf(from), Date.valueOf(to), category);
-        return nz(val);
+    /** Utility and feed expense of every farm in one query: farm id to category to amount. */
+    private Map<UUID, Map<String, BigDecimal>> expensesByFarm(List<Farm> farms, LocalDate from, LocalDate to) {
+        Map<UUID, Map<String, BigDecimal>> out = new HashMap<>();
+        if (farms.isEmpty()) return out;
+        List<Object> args = new ArrayList<>(farms.size() + 2);
+        farms.forEach(f -> args.add(f.getId()));
+        args.add(Date.valueOf(from));
+        args.add(Date.valueOf(to));
+        jdbc.query("select farm_id, category, coalesce(sum(amount_idr), 0) as total from current_farm_expenses"
+                        + " where farm_id in (" + String.join(",", Collections.nCopies(farms.size(), "?")) + ")"
+                        + " and expense_date between ? and ? and category in ('utilities', 'feed')"
+                        + " group by farm_id, category",
+                rs -> {
+                    out.computeIfAbsent(rs.getObject("farm_id", UUID.class), k -> new HashMap<>())
+                            .put(rs.getString("category"), rs.getBigDecimal("total"));
+                }, args.toArray());
+        return out;
     }
 
     // --------------------------------------------------------- Slice 19: Machine Failure Warning
diff --git a/backend/src/main/java/com/bumi/agropastura/controller/ApiController.java b/backend/src/main/java/com/bumi/agropastura/controller/ApiController.java
index 765f70ee..3fdb73b8 100644
--- a/backend/src/main/java/com/bumi/agropastura/controller/ApiController.java
+++ b/backend/src/main/java/com/bumi/agropastura/controller/ApiController.java
@@ -187,14 +187,34 @@ public class ApiController {
         guard.requireRoleOrSpecialistZone(user, farmId, zoneId, Role.FIELD_OPERATOR, AGRONOMIST_ONLY, "water", "crop");
         FieldReading r = inputs.current(zoneId, date);
         if (r == null) return ResponseEntity.noContent().build();
-        return ResponseEntity.ok(new ReadingRequest(zoneId, date,
+        return ResponseEntity.ok(toReadingRequest(r));
+    }
+
+    /** {@link #reading} for every zone of the farm; zones with nothing recorded that day are left out. */
+    @GetMapping("/farms/{farmId}/readings/{date}")
+    public List<ReadingRequest> farmReadings(Authentication auth, @PathVariable UUID farmId,
+                                             @PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
+        requireScopeOrSpecialist(auth, farmId, Role.FIELD_OPERATOR, AGRONOMIST_ONLY, "water", "crop");
+        return inputs.currentForFarm(farmId, date).stream().map(ApiController::toReadingRequest).toList();
+    }
+
+    /** {@link #zoneSnapshots} for every zone of the farm, newest first within each zone. */
+    @GetMapping("/farms/{farmId}/snapshots")
+    public List<SnapshotDto> farmSnapshots(Authentication auth, @PathVariable UUID farmId,
+                                           @RequestParam(defaultValue = "30") int limit) {
+        requireScopeOrSpecialist(auth, farmId, Role.FIELD_OPERATOR, AGRONOMIST_ONLY, "water", "crop");
+        return queries.farmSnapshots(farmId, limit);
+    }
+
+    private static ReadingRequest toReadingRequest(FieldReading r) {
+        return new ReadingRequest(r.getZoneId(), r.getReadingDate(),
                 r.getRainfallMm(), r.getRainfallSource(), r.getRainfallQuality(),
                 r.getTempMaxC(), r.getTempMaxSource(), r.getTempMaxQuality(),
                 r.getEt0Mm(), r.getEt0Source(), r.getEt0Quality(),
                 r.getSoilMoistureMm(), r.getSoilMoistureSource(), r.getSoilMoistureQuality(),
                 r.getTempMinC(), r.getTempMinSource(), r.getTempMinQuality(),
                 r.getRhMeanPct(), r.getRhMeanSource(), r.getRhMeanQuality(),
-                r.getEt0ForecastMm(), r.getEt0ForecastSource(), r.getEt0ForecastQuality()));
+                r.getEt0ForecastMm(), r.getEt0ForecastSource(), r.getEt0ForecastQuality());
     }
 
     @GetMapping("/farms/{farmId}/irrigation-plans")
diff --git a/backend/src/main/java/com/bumi/agropastura/finance/SharedSpaceCostService.java b/backend/src/main/java/com/bumi/agropastura/finance/SharedSpaceCostService.java
index d13aa3e4..a8d0462a 100644
--- a/backend/src/main/java/com/bumi/agropastura/finance/SharedSpaceCostService.java
+++ b/backend/src/main/java/com/bumi/agropastura/finance/SharedSpaceCostService.java
@@ -294,18 +294,13 @@ public class SharedSpaceCostService {
         String ruleName = String.valueOf(rule.get("name"));
 
         BigDecimal poolCost = queryPoolCost(farmId, spaceRefType, spaceRefId, from, to);
-        List<Map<String, Object>> layerRows = jdbc.queryForList("""
-                select id, layer_label, subject_type, subject_id, weight_pct
-                  from shared_space_cost_rule_layers
-                 where farm_id = ? and rule_id = ?
-                 order by layer_label, subject_type, subject_id
-                """, farmId, ruleId);
+        List<Map<String, Object>> layerRows = layerRows(farmId, ruleId);
 
         List<LayerInput> inputs = new ArrayList<>(layerRows.size());
         for (Map<String, Object> lr : layerRows) {
             String st = String.valueOf(lr.get("subject_type"));
             UUID sid = (UUID) lr.get("subject_id");
-            String label = resolveSubjectLabel(farmId, st, sid);
+            String label = subjectLabel(lr);
             BasisMeasurement m = resolveBasis(farmId, basis, st, sid);
             inputs.add(new LayerInput(
                     (UUID) lr.get("id"),
@@ -499,12 +494,8 @@ public class SharedSpaceCostService {
     }
 
     private List<SharedSpaceLayerDto> loadLayerDtos(UUID farmId, UUID ruleId) {
-        List<Map<String, Object>> rows = jdbc.queryForList("""
-                select id, layer_label, subject_type, subject_id, weight_pct
-                  from shared_space_cost_rule_layers
-                 where farm_id = ? and rule_id = ?
-                 order by layer_label, subject_type, subject_id
-                """, farmId, ruleId);
+        List<Map<String, Object>> rows = layerRows(farmId, ruleId);
+
         List<SharedSpaceLayerDto> out = new ArrayList<>(rows.size());
         for (Map<String, Object> r : rows) {
             String st = String.valueOf(r.get("subject_type"));
@@ -512,24 +503,38 @@ public class SharedSpaceCostService {
             out.add(new SharedSpaceLayerDto(
                     (UUID) r.get("id"),
                     String.valueOf(r.get("layer_label")),
-                    st, sid, resolveSubjectLabel(farmId, st, sid),
+                    st, sid, subjectLabel(r),
                     (BigDecimal) r.get("weight_pct"),
                     null, null, null, null, false));
         }
         return out;
     }
 
-    private String resolveSubjectLabel(UUID farmId, String subjectType, UUID subjectId) {
-        String sql = switch (subjectType) {
-            case "batch" -> "select z.code || ' · ' || left(b.id::text, 8) from batches b"
-                    + " join zones z on z.id = b.zone_id where b.farm_id = ? and b.id = ?";
-            case "herd" -> "select code || ' · ' || name from animal_groups where farm_id = ? and id = ?";
-            case "aqua_cohort" -> "select code from aqua_cohorts where farm_id = ? and id = ?";
-            default -> null;
-        };
-        if (sql == null) return subjectType + ":" + subjectId.toString().substring(0, 8);
-        return jdbc.query(sql, (rs, i) -> rs.getString(1), farmId, subjectId)
-                .stream().findFirst().orElse(subjectType + ":" + subjectId.toString().substring(0, 8));
+    /** The layers of a rule with their subject labels, in one query. */
+    private List<Map<String, Object>> layerRows(UUID farmId, UUID ruleId) {
+        return jdbc.queryForList("""
+                select l.id, l.layer_label, l.subject_type, l.subject_id, l.weight_pct,
+                       case l.subject_type
+                            when 'batch' then z.code || ' · ' || left(b.id::text, 8)
+                            when 'herd' then g.code || ' · ' || g.name
+                            when 'aqua_cohort' then c.code
+                       end as subject_label
+                  from shared_space_cost_rule_layers l
+                  left join batches b on l.subject_type = 'batch' and b.farm_id = l.farm_id and b.id = l.subject_id
+                  left join zones z on z.id = b.zone_id
+                  left join animal_groups g on l.subject_type = 'herd' and g.farm_id = l.farm_id
+                                           and g.id = l.subject_id
+                  left join aqua_cohorts c on l.subject_type = 'aqua_cohort' and c.farm_id = l.farm_id
+                                          and c.id = l.subject_id
+                 where l.farm_id = ? and l.rule_id = ?
+                 order by l.layer_label, l.subject_type, l.subject_id
+                """, farmId, ruleId);
+    }
+
+    private static String subjectLabel(Map<String, Object> layerRow) {
+        Object label = layerRow.get("subject_label");
+        if (label != null) return label.toString();
+        return layerRow.get("subject_type") + ":" + String.valueOf(layerRow.get("subject_id")).substring(0, 8);
     }
 
     private LocalDate farmToday(UUID farmId) {
diff --git a/backend/src/main/java/com/bumi/agropastura/inventory/InventoryService.java b/backend/src/main/java/com/bumi/agropastura/inventory/InventoryService.java
index 9fd0071c..9cde8136 100644
--- a/backend/src/main/java/com/bumi/agropastura/inventory/InventoryService.java
+++ b/backend/src/main/java/com/bumi/agropastura/inventory/InventoryService.java
@@ -19,6 +19,8 @@ import java.time.LocalDate;
 import java.time.OffsetDateTime;
 import java.time.ZoneId;
 import java.util.ArrayList;
+import java.util.Collection;
+import java.util.Collections;
 import java.util.HashMap;
 import java.util.List;
 import java.util.Map;
@@ -1063,6 +1065,25 @@ public class InventoryService {
                 rs.getString("status"));
     }
 
+    /** {@link #lotUnitCost} for many lots in one query. Lots without a usable cost are absent. */
+    Map<UUID, BigDecimal> lotUnitCosts(UUID farmId, Collection<UUID> lotIds) {
+        Map<UUID, BigDecimal> costs = new HashMap<>();
+        if (lotIds.isEmpty()) return costs;
+        List<Object> args = new ArrayList<>();
+        args.add(farmId);
+        args.addAll(lotIds);
+        jdbc.query("select lot_id, case when count(*) filter (where unit_cost_idr is null) = 0"
+                        + " and coalesce(sum(quantity), 0) > 0"
+                        + " then round(coalesce(sum(total_cost_idr), 0) / sum(quantity), 2)"
+                        + " else null end unit_cost"
+                        + " from inv_ledger where farm_id = ? and movement_type = 'receipt' and lot_id in ("
+                        + String.join(",", Collections.nCopies(lotIds.size(), "?")) + ") group by lot_id",
+                rs -> {
+                    costs.put(rs.getObject("lot_id", UUID.class), rs.getBigDecimal("unit_cost"));
+                }, args.toArray());
+        return costs;
+    }
+
     BigDecimal lotUnitCost(UUID farmId, UUID lotId) {
         return jdbc.queryForObject(
                 "select case when count(*) > 0 and count(*) filter (where unit_cost_idr is null) = 0"
diff --git a/backend/src/main/java/com/bumi/agropastura/inventory/StockCountService.java b/backend/src/main/java/com/bumi/agropastura/inventory/StockCountService.java
index ca093a39..292c5028 100644
--- a/backend/src/main/java/com/bumi/agropastura/inventory/StockCountService.java
+++ b/backend/src/main/java/com/bumi/agropastura/inventory/StockCountService.java
@@ -21,6 +21,8 @@ import java.time.Instant;
 import java.time.temporal.ChronoUnit;
 import java.util.ArrayList;
 import java.util.HashMap;
+import java.util.LinkedHashMap;
+import java.util.Collections;
 import java.util.HashSet;
 import java.util.List;
 import java.util.Map;
@@ -85,17 +87,25 @@ public class StockCountService {
 
     @Transactional(readOnly = true)
     public List<StockCountDto> list(UUID farmId, String status, boolean showBook) {
-        List<UUID> ids = jdbc.queryForList("select id from inv_stock_counts where farm_id = ?"
-                + " and status = coalesce(?::text, status) order by counted_at desc limit 100",
-                UUID.class, farmId, blankToNull(status));
-        return ids.stream().map(id -> get(farmId, id, showBook)).toList();
+        List<Map<String, Object>> counts = jdbc.queryForList(COUNT_SELECT + " where c.farm_id = ?"
+                + " and c.status = coalesce(?::text, c.status) order by c.counted_at desc limit 100",
+                farmId, blankToNull(status));
+        return assemble(farmId, counts, showBook);
     }
 
+    private static final String COUNT_SELECT = "select c.*, b.code bin_code from inv_stock_counts c"
+            + " join inv_bins b on b.id = c.bin_id";
+
     private record Line(UUID id, UUID itemId, String itemName, String uom, UUID lotId, String lotCode,
                         BigDecimal counted) {
     }
 
     private record Book(BigDecimal atCount, BigDecimal now, boolean moved, boolean countedAgain) {
+        static final Book NONE = new Book(BigDecimal.ZERO, BigDecimal.ZERO, false, false);
+    }
+
+    /** One lot in a counted bin: its ledger totals and the names needed for a "not counted" row. */
+    private record BinLot(UUID lotId, String lotCode, UUID itemId, String itemName, String uom, Book book) {
     }
 
     private Book book(UUID farmId, UUID binId, UUID lotId, Timestamp countedAt) {
@@ -109,40 +119,110 @@ public class StockCountService {
                 countedAt, countedAt, countedAt, farmId, binId, lotId);
     }
 
-    private List<Line> lines(UUID farmId, UUID countId) {
-        return jdbc.query("select l.id, l.item_id, i.name, i.uom_code, l.lot_id,"
+    private Map<UUID, List<Line>> lines(UUID farmId, List<UUID> countIds) {
+        Map<UUID, List<Line>> out = new HashMap<>();
+        jdbc.query("select l.count_id, l.id, l.item_id, i.name, i.uom_code, l.lot_id,"
                         + " coalesce(lot.lot_code, l.found_lot_code) lot_code, l.counted_qty"
                         + " from inv_stock_count_lines l join inv_items i on i.id = l.item_id"
                         + " left join inv_lots lot on lot.id = l.lot_id"
-                        + " where l.farm_id = ? and l.count_id = ? order by i.name, lot_code",
-                (rs, n) -> new Line(rs.getObject("id", UUID.class), rs.getObject("item_id", UUID.class),
-                        rs.getString("name"), rs.getString("uom_code"), rs.getObject("lot_id", UUID.class),
-                        rs.getString("lot_code"), rs.getBigDecimal("counted_qty")),
-                farmId, countId);
+                        + " where l.farm_id = ? and l.count_id in (" + marks(countIds.size()) + ")"
+                        + " order by i.name, lot_code",
+                rs -> {
+                    out.computeIfAbsent(rs.getObject("count_id", UUID.class), k -> new ArrayList<>())
+                            .add(new Line(rs.getObject("id", UUID.class), rs.getObject("item_id", UUID.class),
+                                    rs.getString("name"), rs.getString("uom_code"),
+                                    rs.getObject("lot_id", UUID.class), rs.getString("lot_code"),
+                                    rs.getBigDecimal("counted_qty")));
+                }, farmAnd(farmId, countIds));
+        return out;
+    }
+
+    /** Book quantity and applied correction of every posted line, keyed by line id. */
+    private Map<UUID, BigDecimal[]> postings(UUID farmId, List<UUID> countIds) {
+        Map<UUID, BigDecimal[]> posted = new HashMap<>();
+        if (countIds.isEmpty()) return posted;
+        jdbc.query("select p.line_id, p.book_qty, p.correction_qty, p.applied from inv_stock_count_postings p"
+                        + " join inv_stock_count_lines l on l.id = p.line_id where l.farm_id = ? and l.count_id in ("
+                        + marks(countIds.size()) + ")",
+                rs -> {
+                    posted.put(rs.getObject("line_id", UUID.class), new BigDecimal[]{rs.getBigDecimal("book_qty"),
+                            rs.getBoolean("applied") ? rs.getBigDecimal("correction_qty") : BigDecimal.ZERO});
+                }, farmAnd(farmId, countIds));
+        return posted;
+    }
+
+    /** Ledger totals of every lot in each count's bin, as of that count. One query for all counts. */
+    private Map<UUID, Map<UUID, BinLot>> books(UUID farmId, List<UUID> countIds) {
+        Map<UUID, Map<UUID, BinLot>> out = new HashMap<>();
+        jdbc.query("select c.id count_id, lot.id lot_id, lot.lot_code, i.id item_id, i.name, i.uom_code,"
+                        + " coalesce(sum(l.quantity) filter (where l.created_at <= c.counted_at), 0) at_count,"
+                        + " coalesce(sum(l.quantity), 0) now_qty,"
+                        + " coalesce(bool_or(l.created_at > c.counted_at), false) moved,"
+                        + " coalesce(bool_or(l.created_at > c.counted_at and l.reference_type = 'stock_count'),"
+                        + " false) recounted"
+                        + " from inv_stock_counts c"
+                        + " join inv_ledger l on l.farm_id = c.farm_id and l.bin_id = c.bin_id"
+                        + " join inv_lots lot on lot.id = l.lot_id join inv_items i on i.id = l.item_id"
+                        + " where c.farm_id = ? and c.id in (" + marks(countIds.size()) + ")"
+                        + " group by c.id, lot.id, lot.lot_code, i.id, i.name, i.uom_code"
+                        + " order by i.name, lot.lot_code",
+                rs -> {
+                    UUID lotId = rs.getObject("lot_id", UUID.class);
+                    out.computeIfAbsent(rs.getObject("count_id", UUID.class), k -> new LinkedHashMap<>())
+                            .put(lotId, new BinLot(lotId, rs.getString("lot_code"),
+                                    rs.getObject("item_id", UUID.class), rs.getString("name"),
+                                    rs.getString("uom_code"),
+                                    new Book(rs.getBigDecimal("at_count"), rs.getBigDecimal("now_qty"),
+                                            rs.getBoolean("moved"), rs.getBoolean("recounted"))));
+                }, farmAnd(farmId, countIds));
+        return out;
+    }
+
+    private static String marks(int n) {
+        return String.join(",", Collections.nCopies(n, "?"));
+    }
+
+    private static Object[] farmAnd(UUID farmId, List<UUID> ids) {
+        List<Object> args = new ArrayList<>(ids.size() + 1);
+        args.add(farmId);
+        args.addAll(ids);
+        return args.toArray();
     }
 
     public StockCountDto get(UUID farmId, UUID id, boolean showBook) {
-        List<Map<String, Object>> found = jdbc.queryForList("select c.*, b.code bin_code from inv_stock_counts c"
-                + " join inv_bins b on b.id = c.bin_id where c.farm_id = ? and c.id = ?", farmId, id);
+        List<Map<String, Object>> found = jdbc.queryForList(COUNT_SELECT + " where c.farm_id = ? and c.id = ?",
+                farmId, id);
         if (found.isEmpty()) throw new AccessDeniedException("access denied");
-        Map<String, Object> count = found.get(0);
-        UUID binId = (UUID) count.get("bin_id");
+        return assemble(farmId, found, showBook).get(0);
+    }
+
+    /** Builds the views with a fixed number of queries, however many counts and lines there are. */
+    private List<StockCountDto> assemble(UUID farmId, List<Map<String, Object>> counts, boolean showBook) {
+        if (counts.isEmpty()) return List.of();
+        List<UUID> ids = counts.stream().map(c -> (UUID) c.get("id")).toList();
+        Map<UUID, List<Line>> lines = lines(farmId, ids);
+        Map<UUID, BigDecimal[]> posted = postings(farmId, counts.stream()
+                .filter(c -> "posted".equals(c.get("status"))).map(c -> (UUID) c.get("id")).toList());
+        Map<UUID, Map<UUID, BinLot>> books = showBook ? books(farmId, ids) : Map.of();
+        Map<UUID, BigDecimal> unitCosts = showBook
+                ? inventory.lotUnitCosts(farmId, lines.values().stream().flatMap(List::stream)
+                        .map(Line::lotId).filter(Objects::nonNull).distinct().toList())
+                : Map.of();
+        return counts.stream().map(c -> {
+            UUID id = (UUID) c.get("id");
+            return view(c, lines.getOrDefault(id, List.of()), books.getOrDefault(id, Map.of()), posted,
+                    unitCosts, showBook);
+        }).toList();
+    }
+
+    private StockCountDto view(Map<String, Object> count, List<Line> lines, Map<UUID, BinLot> binLots,
+                               Map<UUID, BigDecimal[]> posted, Map<UUID, BigDecimal> unitCosts, boolean showBook) {
         Timestamp countedAt = (Timestamp) count.get("counted_at");
         String status = (String) count.get("status");
 
-        Map<UUID, BigDecimal[]> posted = new HashMap<>();
-        if (status.equals("posted")) {
-            jdbc.query("select p.line_id, p.book_qty, p.correction_qty, p.applied from inv_stock_count_postings p"
-                    + " join inv_stock_count_lines l on l.id = p.line_id where l.farm_id = ? and l.count_id = ?",
-                    rs -> {
-                        posted.put(rs.getObject("line_id", UUID.class), new BigDecimal[]{rs.getBigDecimal("book_qty"),
-                                rs.getBoolean("applied") ? rs.getBigDecimal("correction_qty") : BigDecimal.ZERO});
-                    }, farmId, id);
-        }
-
         List<StockCountLineDto> out = new ArrayList<>();
         Set<UUID> counted = new HashSet<>();
-        for (Line line : lines(farmId, id)) {
+        for (Line line : lines) {
             List<String> flags = new ArrayList<>();
             BigDecimal atCount = null;
             BigDecimal now = null;
@@ -152,7 +232,8 @@ public class StockCountService {
             } else {
                 counted.add(line.lotId());
                 if (showBook) {
-                    Book book = book(farmId, binId, line.lotId(), countedAt);
+                    BinLot binLot = binLots.get(line.lotId());
+                    Book book = binLot == null ? Book.NONE : binLot.book();
                     BigDecimal[] done = posted.get(line.id());
                     atCount = done != null ? done[0] : book.atCount();
                     now = book.now();
@@ -164,28 +245,20 @@ public class StockCountService {
             }
             out.add(new StockCountLineDto(line.id(), line.itemId(), line.itemName(), line.uom(), line.lotId(),
                     line.lotCode(), line.counted(), atCount, now, correction,
-                    showBook && line.lotId() != null ? inventory.lotUnitCost(farmId, line.lotId()) : null,
+                    showBook && line.lotId() != null ? unitCosts.get(line.lotId()) : null,
                     List.copyOf(flags)));
         }
-        if (showBook) {
-            jdbc.query("select lot.id lot_id, lot.lot_code, i.id item_id, i.name, i.uom_code,"
-                    + " sum(l.quantity) at_count from inv_ledger l join inv_lots lot on lot.id = l.lot_id"
-                    + " join inv_items i on i.id = l.item_id"
-                    + " where l.farm_id = ? and l.bin_id = ? and l.created_at <= ?"
-                    + " group by lot.id, lot.lot_code, i.id, i.name, i.uom_code having sum(l.quantity) > 0", rs -> {
-                UUID lotId = rs.getObject("lot_id", UUID.class);
-                if (!counted.contains(lotId)) {
-                    out.add(new StockCountLineDto(null, rs.getObject("item_id", UUID.class), rs.getString("name"),
-                            rs.getString("uom_code"), lotId, rs.getString("lot_code"), null,
-                            rs.getBigDecimal("at_count"), null, null, null, List.of("NOT_COUNTED")));
-                }
-            }, farmId, binId, countedAt);
+        for (BinLot lot : binLots.values()) {
+            if (!counted.contains(lot.lotId()) && lot.book().atCount().signum() > 0) {
+                out.add(new StockCountLineDto(null, lot.itemId(), lot.itemName(), lot.uom(), lot.lotId(),
+                        lot.lotCode(), null, lot.book().atCount(), null, null, null, List.of("NOT_COUNTED")));
+            }
         }
         UUID recordedBy = (UUID) count.get("recorded_by");
         UUID decidedBy = (UUID) count.get("decided_by");
-        return new StockCountDto(id, binId, (String) count.get("bin_code"), countedAt.toInstant(),
-                (String) count.get("notes"), status, recordedBy, decidedBy, (String) count.get("decision_note"),
-                Objects.equals(recordedBy, decidedBy), out);
+        return new StockCountDto((UUID) count.get("id"), (UUID) count.get("bin_id"), (String) count.get("bin_code"),
+                countedAt.toInstant(), (String) count.get("notes"), status, recordedBy, decidedBy,
+                (String) count.get("decision_note"), Objects.equals(recordedBy, decidedBy), out);
     }
 
     /** All lines post in one transaction, so a refused line leaves the count waiting. */
@@ -198,7 +271,7 @@ public class StockCountService {
         UUID binId = (UUID) count.get("bin_id");
         Timestamp countedAt = (Timestamp) count.get("counted_at");
 
-        List<Line> lines = lines(farmId, id).stream().filter(l -> l.lotId() != null).toList();
+        List<Line> lines = lines(farmId, List.of(id)).getOrDefault(id, List.of()).stream().filter(l -> l.lotId() != null).toList();
         // Same order as a delivery confirmation, so the two cannot deadlock.
         lines.stream().map(Line::itemId).distinct().sorted(java.util.Comparator.comparing(UUID::toString)).forEach(item ->
                 jdbc.queryForList("select id from inv_items where id = ? for update", item));
diff --git a/backend/src/main/java/com/bumi/agropastura/service/AttachmentService.java b/backend/src/main/java/com/bumi/agropastura/service/AttachmentService.java
index c4195ccd..861b8fdc 100644
--- a/backend/src/main/java/com/bumi/agropastura/service/AttachmentService.java
+++ b/backend/src/main/java/com/bumi/agropastura/service/AttachmentService.java
@@ -24,6 +24,11 @@ import org.springframework.web.server.ResponseStatusException;
 
 import java.io.ByteArrayOutputStream;
 import java.io.IOException;
+import java.io.OutputStream;
+import java.security.DigestInputStream;
+import java.security.MessageDigest;
+import java.security.NoSuchAlgorithmException;
+import java.util.HexFormat;
 import java.io.RandomAccessFile;
 import java.io.UncheckedIOException;
 import java.nio.charset.StandardCharsets;
@@ -233,7 +238,7 @@ public class AttachmentService {
         }
         String actual;
         try {
-            actual = IdempotencyService.sha256Hex(Files.readAllBytes(path(id)));
+            actual = sha256OfFile(path(id));
         } catch (IOException e) {
             actual = "";
         }
@@ -271,6 +276,20 @@ public class AttachmentService {
         return find("id = ?", id).dto();
     }
 
+    /** Hashes through a small buffer, so concurrent uploads do not each hold a whole file in memory. */
+    private static String sha256OfFile(Path file) throws IOException {
+        MessageDigest digest;
+        try {
+            digest = MessageDigest.getInstance("SHA-256");
+        } catch (NoSuchAlgorithmException e) {
+            throw new IllegalStateException("SHA-256 unavailable", e);
+        }
+        try (InputStream in = new DigestInputStream(Files.newInputStream(file), digest)) {
+            in.transferTo(OutputStream.nullOutputStream());
+        }
+        return HexFormat.of().formatHex(digest.digest());
+    }
+
     private AttachmentDto completeRemote(UUID id, Row row, AttachmentStorage store, String baseKey) {
         byte[] assembled;
         try {
diff --git a/backend/src/main/java/com/bumi/agropastura/service/FaunaRationService.java b/backend/src/main/java/com/bumi/agropastura/service/FaunaRationService.java
index 69e6d62d..94bcc877 100644
--- a/backend/src/main/java/com/bumi/agropastura/service/FaunaRationService.java
+++ b/backend/src/main/java/com/bumi/agropastura/service/FaunaRationService.java
@@ -114,11 +114,16 @@ public class FaunaRationService implements ModuleRunner {
                 ? RationStageReader.Factors.from(day.config().getConfig()) : RationStageReader.Factors.NONE;
         Integer lateDays = staged ? stages.latePregnancyDays(farmId, date) : null;
         FaunaRationV3Module.Stage stageToday = null;
+        // loaded once for the whole window: one query each, not one per day
+        LocalDate from = date.minusDays(config.windowDays() - 1L);
+        List<PlanRow> plans = planRows(farmId, groupId, date);
+        Map<LocalDate, Long> heads = heads(groupId, from, date);
+        Map<LocalDate, Heat> heats = heats(farmId, groupId, from, date, day);
         List<DayInput> window = new ArrayList<>();
-        for (LocalDate d = date.minusDays(config.windowDays() - 1L); !d.isAfter(date); d = d.plusDays(1)) {
+        for (LocalDate d = from; !d.isAfter(date); d = d.plusDays(1)) {
             Feed feed = feeds.get(d);
-            double perHead = plan(farmId, groupId, d).stream().mapToDouble(Item::kgPerHeadDay).sum();
-            long head = heads(groupId, d);
+            double perHead = planOn(plans, d).stream().mapToDouble(Item::kgPerHeadDay).sum();
+            long head = heads.getOrDefault(d, 0L);
             double stageFactor = 1.0;
             if (staged) {
                 Collection<MotherCareReader.Dam> dams = stages.dams(farmId, d).values();
@@ -127,13 +132,13 @@ public class FaunaRationService implements ModuleRunner {
                 stageFactor = stage.factor();
                 if (d.equals(date)) stageToday = stage;
             }
-            window.add(new DayInput(d, head, perHead, heat(farmId, groupId, d, day),
+            window.add(new DayInput(d, head, perHead, heats.getOrDefault(d, Heat.UNMEASURED),
                     feed == null || feed.unreadable() ? null : feed.kg(),
                     feed != null && feed.unreadable() ? "a feeding of this day is not logged in kg" : null,
                     stageFactor));
         }
 
-        List<Item> items = plan(farmId, groupId, date);
+        List<Item> items = planOn(plans, date);
         LocalDate today = LocalDate.now(clock.withZone(day.tz()));
         List<Stock> stock = null;
         String skip = null;
@@ -155,7 +160,7 @@ public class FaunaRationService implements ModuleRunner {
         day.provenance().put("herdCode", code);
         day.provenance().put("items", items.stream().map(Item::itemCode).toList());
 
-        RationInput input = new RationInput(species, heads(groupId, date), day.closed(), window, items, stock, skip,
+        RationInput input = new RationInput(species, heads.getOrDefault(date, 0L), day.closed(), window, items, stock, skip,
                 gain(farmId, groupId, date, config), config, thresholdKey, harvestMode, noFeedReason);
         NutrientInput nutrients = dryMatter ? nutrients(farmId, groupId, items, day) : null;
         TelemetryModule module = staged ? new FaunaRationV3Module(input, nutrients, stageToday)
@@ -230,27 +235,52 @@ public class FaunaRationService implements ModuleRunner {
 
     /** Head on the farm-local day; 0 before the herd existed. */
     private long heads(UUID groupId, LocalDate d) {
-        List<Long> n = jdbc.queryForList("""
-                select g.initial_head + coalesce((select sum(livestock_head_delta(e)) from livestock_events e
-                        where e.group_id = g.id and livestock_day(e.farm_id, e.observed_at) <= ?), 0)
+        return heads(groupId, d, d).getOrDefault(d, 0L);
+    }
+
+    /** Head count of each day. Days before the herd existed are absent. */
+    private Map<LocalDate, Long> heads(UUID groupId, LocalDate from, LocalDate to) {
+        Map<LocalDate, Long> out = new HashMap<>();
+        jdbc.query("""
+                select d.day, g.initial_head + coalesce((select sum(livestock_head_delta(e)) from livestock_events e
+                           where e.group_id = g.id and livestock_day(e.farm_id, e.observed_at) <= d.day), 0) as heads
                   from animal_groups g
-                 where g.id = ? and (livestock_day(g.farm_id, g.created_at) <= ?
-                       or exists (select 1 from livestock_events e where e.group_id = g.id
-                                   and livestock_day(e.farm_id, e.observed_at) <= ?))""",
-                Long.class, d, groupId, d, d);
-        return n.isEmpty() ? 0 : Math.max(0, n.get(0));
+                 cross join (select s::date as day
+                               from generate_series(?::date, ?::date, interval '1 day') s) d
+                 where g.id = ? and (livestock_day(g.farm_id, g.created_at) <= d.day
+                        or exists (select 1 from livestock_events e where e.group_id = g.id
+                                      and livestock_day(e.farm_id, e.observed_at) <= d.day))""", rs -> {
+            out.put(rs.getObject("day", LocalDate.class), Math.max(0, rs.getLong("heads")));
+        }, from, to, groupId);
+        return out;
     }
 
     /** Ration lines in force on day d: per feed item the newest plan with valid_from <= d; 0 kg removes a line. */
-    private List<Item> plan(UUID farmId, UUID groupId, LocalDate d) {
+    private record PlanRow(LocalDate validFrom, Item item) {}
+
+    /** Every plan row in force up to {@code to}, per item newest first. */
+    private List<PlanRow> planRows(UUID farmId, UUID groupId, LocalDate to) {
         return jdbc.query("""
-                select distinct on (p.item_id) p.item_id, i.code, p.kg_per_head_day
+                select p.item_id, i.code, p.kg_per_head_day, p.valid_from
                   from lvs_ration_plans p join inv_items i on i.id = p.item_id
                  where p.farm_id = ? and p.group_id = ? and p.valid_from <= ?
                  order by p.item_id, p.valid_from desc, p.created_at desc""",
-                (rs, n) -> new Item(rs.getString("item_id"), rs.getString("code"),
-                        rs.getDouble("kg_per_head_day")), farmId, groupId, d)
-                .stream().filter(i -> i.kgPerHeadDay() > 0).toList();
+                (rs, n) -> new PlanRow(rs.getObject("valid_from", LocalDate.class),
+                        new Item(rs.getString("item_id"), rs.getString("code"), rs.getDouble("kg_per_head_day"))),
+                farmId, groupId, to);
+    }
+
+    /** Per item the newest row in force on the day; items stopped with zero kg are left out. */
+    private static List<Item> planOn(List<PlanRow> rows, LocalDate d) {
+        Map<String, Item> newest = new LinkedHashMap<>();
+        for (PlanRow row : rows) {
+            if (!row.validFrom().isAfter(d)) newest.putIfAbsent(row.item().itemId(), row.item());
+        }
+        return newest.values().stream().filter(i -> i.kgPerHeadDay() > 0).toList();
+    }
+
+    private List<Item> plan(UUID farmId, UUID groupId, LocalDate d) {
+        return planOn(planRows(farmId, groupId, d), d);
     }
 
     private record Feed(double kg, boolean unreadable) {}
@@ -272,31 +302,67 @@ public class FaunaRationService implements ModuleRunner {
     }
 
     /** Heat of the herd's pen of that day, from the accepted fauna.thi@1 result of the same day. */
-    private Heat heat(UUID farmId, UUID groupId, LocalDate d, ModuleRunRecorder.Day day) {
-        List<UUID> pen = jdbc.queryForList("""
-                select coalesce(
-                  (select e.to_pen_id from livestock_events e where e.group_id = g.id and e.event_type = 'movement'
-                      and livestock_day(e.farm_id, e.observed_at) <= ? order by e.observed_at desc, e.created_at desc limit 1),
-                  (select e.from_pen_id from livestock_events e where e.group_id = g.id and e.event_type = 'movement'
-                      and livestock_day(e.farm_id, e.observed_at) > ? order by e.observed_at, e.created_at limit 1),
-                  g.pen_id)
-                  from animal_groups g where g.id = ? and g.farm_id = ?""", UUID.class, d, d, groupId, farmId);
-        if (pen.isEmpty() || pen.get(0) == null) return Heat.UNMEASURED;
-        List<Map<String, Object>> rows = jdbc.queryForList("""
-                select id, outputs::text as outputs, flags::text as flags from calculation_results
-                 where farm_id = ? and module_key = ? and subject_type = 'herd_pen' and subject_id = ?
-                   and period_start = ? and is_latest_accepted""", farmId, FaunaThiModule.KEY, pen.get(0),
-                java.sql.Timestamp.from(d.atStartOfDay(day.tz()).toInstant()));
-        if (rows.isEmpty()) return Heat.UNMEASURED;
-        JsonNode flags = tree((String) rows.get(0).get("flags"));
+    /** An accepted pen heat result, by its own id for the provenance. */
+    private record PenHeat(UUID resultId, Heat heat) {}
+
+    /** The heat of each day in the pen the herd was in that day. Days with no result are absent. */
+    private Map<LocalDate, Heat> heats(UUID farmId, UUID groupId, LocalDate from, LocalDate to,
+                                       ModuleRunRecorder.Day day) {
+        Map<LocalDate, UUID> pens = new LinkedHashMap<>();
+        jdbc.query("""
+                select d.day, coalesce(
+                    (select e.to_pen_id from livestock_events e where e.group_id = g.id and e.event_type = 'movement'
+                       and livestock_day(e.farm_id, e.observed_at) <= d.day
+                      order by e.observed_at desc, e.created_at desc limit 1),
+                    (select e.from_pen_id from livestock_events e where e.group_id = g.id and e.event_type = 'movement'
+                       and livestock_day(e.farm_id, e.observed_at) > d.day
+                      order by e.observed_at, e.created_at limit 1),
+                    g.pen_id) as pen_id
+                  from animal_groups g
+                 cross join (select s::date as day
+                               from generate_series(?::date, ?::date, interval '1 day') s) d
+                 where g.id = ? and g.farm_id = ?
+                 order by d.day""", rs -> {
+            UUID pen = rs.getObject("pen_id", UUID.class);
+            if (pen != null) pens.put(rs.getObject("day", LocalDate.class), pen);
+        }, from, to, groupId, farmId);
+        if (pens.isEmpty()) return Map.of();
+
+        Set<UUID> penIds = new LinkedHashSet<>(pens.values());
+        List<Object> args = new ArrayList<>();
+        args.add(farmId);
+        args.add(FaunaThiModule.KEY);
+        args.addAll(penIds);
+        args.add(java.sql.Timestamp.from(from.atStartOfDay(day.tz()).toInstant()));
+        args.add(java.sql.Timestamp.from(to.atStartOfDay(day.tz()).toInstant()));
+        Map<String, PenHeat> results = new HashMap<>();
+        jdbc.query("select id, subject_id, period_start, outputs::text as outputs, flags::text as flags"
+                + " from calculation_results where farm_id = ? and module_key = ? and subject_type = 'herd_pen'"
+                + " and subject_id in (" + String.join(",", Collections.nCopies(penIds.size(), "?")) + ")"
+                + " and period_start between ? and ? and is_latest_accepted", rs -> {
+            String key = rs.getObject("subject_id", UUID.class) + "@" + rs.getTimestamp("period_start").toInstant();
+            results.putIfAbsent(key, new PenHeat(rs.getObject("id", UUID.class),
+                    heatOf(rs.getString("outputs"), rs.getString("flags"))));
+        }, args.toArray());
+
+        Map<LocalDate, Heat> out = new HashMap<>();
+        pens.forEach((d, pen) -> {
+            PenHeat found = results.get(pen + "@" + d.atStartOfDay(day.tz()).toInstant());
+            if (found == null) return;
+            day.ref("prior_result", found.resultId(),
+                    Map.of("module", FaunaThiModule.KEY, "date", d.toString(), "heat", found.heat().name()));
+            out.put(d, found.heat());
+        });
+        return out;
+    }
+
+    private Heat heatOf(String outputsJson, String flagsJson) {
+        JsonNode flags = tree(flagsJson);
         Set<String> codes = new HashSet<>();
         flags.path("alertCodes").forEach(c -> codes.add(c.asText()));
-        Heat heat = codes.contains(FaunaThiModule.CRITICAL) ? Heat.CRITICAL
+        return codes.contains(FaunaThiModule.CRITICAL) ? Heat.CRITICAL
                 : codes.contains(FaunaThiModule.MILD) ? Heat.MILD
-                : tree((String) rows.get(0).get("outputs")).hasNonNull("hoursMild") ? Heat.NORMAL : Heat.UNMEASURED;
-        day.ref("prior_result", (UUID) rows.get(0).get("id"),
-                Map.of("module", FaunaThiModule.KEY, "date", d.toString(), "heat", heat.name()));
-        return heat;
+                : tree(outputsJson).hasNonNull("hoursMild") ? Heat.NORMAL : Heat.UNMEASURED;
     }
 
     /** Usable stock (not expired, not held by a reservation) of the herd's items against the whole farm's need. */
diff --git a/backend/src/main/java/com/bumi/agropastura/service/InputService.java b/backend/src/main/java/com/bumi/agropastura/service/InputService.java
index d4c6efdf..6dcbc3de 100644
--- a/backend/src/main/java/com/bumi/agropastura/service/InputService.java
+++ b/backend/src/main/java/com/bumi/agropastura/service/InputService.java
@@ -120,6 +120,14 @@ public class InputService {
         return "missing".equals(incoming) && "weather_api".equals(oldSource) && "imported".equals(oldQuality);
     }
 
+    /** The current revision of that day for every zone of the farm that has one. */
+    public List<FieldReading> currentForFarm(UUID farmId, LocalDate date) {
+        return readings.selectList(new LambdaQueryWrapper<FieldReading>()
+                .apply("zone_id in (select id from zones where farm_id = {0})", farmId)
+                .eq(FieldReading::getReadingDate, date)
+                .eq(FieldReading::getIsCurrent, true));
+    }
+
     /** The zone's current revision of that day, or null. */
     public FieldReading current(UUID zoneId, LocalDate date) {
         return readings.selectOne(new LambdaQueryWrapper<FieldReading>()
diff --git a/backend/src/main/java/com/bumi/agropastura/service/QueryService.java b/backend/src/main/java/com/bumi/agropastura/service/QueryService.java
index b097ce70..5c0174a3 100644
--- a/backend/src/main/java/com/bumi/agropastura/service/QueryService.java
+++ b/backend/src/main/java/com/bumi/agropastura/service/QueryService.java
@@ -78,6 +78,21 @@ public class QueryService {
         return zoneSnapshots(zoneId, limit, 0);
     }
 
+    /** The newest {@code limit} snapshots of every zone of the farm, in one query. */
+    public List<SnapshotDto> farmSnapshots(UUID farmId, int limit) {
+        int boundedLimit = Math.max(1, Math.min(limit, 200));
+        return snapshots.selectList(new LambdaQueryWrapper<WaterBalanceSnapshot>()
+                        .apply("id in (select ranked.id from (select s.id, row_number() over (partition by s.zone_id"
+                                + " order by s.snapshot_date desc, s.created_at desc, s.id desc) as position"
+                                + " from water_balance_snapshots s join zones z on z.id = s.zone_id"
+                                + " where z.farm_id = {0}) ranked where ranked.position <= {1})", farmId, boundedLimit)
+                        .orderByAsc(WaterBalanceSnapshot::getZoneId)
+                        .orderByDesc(WaterBalanceSnapshot::getSnapshotDate)
+                        .orderByDesc(WaterBalanceSnapshot::getCreatedAt)
+                        .orderByDesc(WaterBalanceSnapshot::getId))
+                .stream().map(RunService::toDto).toList();
+    }
+
     /** Paged history for one zone, newest first; stable tie-break on id. */
     public List<SnapshotDto> zoneSnapshots(UUID zoneId, int limit, int offset) {
         int boundedLimit = Math.max(1, Math.min(limit, 200));
diff --git a/frontend/src/api/client.ts b/frontend/src/api/client.ts
index 2f10e64b..35c2f98f 100644
--- a/frontend/src/api/client.ts
+++ b/frontend/src/api/client.ts
@@ -1078,6 +1078,13 @@ export const api = {
   deviceHealth: (farmId: string) => request<DeviceHealth[]>(`/farms/${farmId}/devices/health`),
   zoneSnapshots: (farmId: string, zoneId: string, limit = 30, offset = 0) =>
     request<Snapshot[]>(`/farms/${farmId}/zones/${zoneId}/snapshots?limit=${limit}&offset=${offset}`),
+  /** The newest `limit` snapshots of every zone of the farm, grouped by zone id. One request instead of one per zone. */
+  farmSnapshots: async (farmId: string, limit = 30) => {
+    const rows = await request<Snapshot[]>(`/farms/${farmId}/snapshots?limit=${limit}`)
+    const byZone: Record<string, Snapshot[]> = {}
+    for (const row of rows) (byZone[row.zoneId] ??= []).push(row)
+    return byZone
+  },
   alerts: (farmId: string, query: AlertQuery = {}) =>
     request<Alert[]>(`/farms/${farmId}/alerts?${buildAlertParams({ ...query, paged: false })}`),
   alertsPage: async (farmId: string, query: AlertQuery = {}) => {
@@ -1089,6 +1096,11 @@ export const api = {
   /** Nothing comes back (204) when the day has no reading yet. */
   currentReading: (farmId: string, zoneId: string, date: string) =>
     request<ReadingRequest | undefined>(`/farms/${farmId}/zones/${zoneId}/readings/${date}`),
+  /** {@link currentReading} for every zone of the farm, keyed by zone id; zones without a reading are absent. */
+  currentReadings: async (farmId: string, date: string) => {
+    const rows = await request<ReadingRequest[]>(`/farms/${farmId}/readings/${date}`)
+    return Object.fromEntries(rows.map((row) => [row.zoneId, row])) as Record<string, ReadingRequest | undefined>
+  },
   getWeatherForecast: (farmId: string) => request<WeatherForecastResponseDto>(`/farms/${farmId}/weather/forecast`),
   syncWeather: (farmId: string) => post<WeatherForecastResponseDto>(`/farms/${farmId}/weather/sync`),
   /** Reuse the same key when retrying the same click so a retry cannot create a second run. */
diff --git a/frontend/src/components/DailyAndComparison.tsx b/frontend/src/components/DailyAndComparison.tsx
index 12764e1b..e30c194e 100644
--- a/frontend/src/components/DailyAndComparison.tsx
+++ b/frontend/src/components/DailyAndComparison.tsx
@@ -92,9 +92,10 @@ export function MorningRound({ farm, zones, locale, canRun, onChanged, briefing
   useEffect(() => {
     let current = true
     setLoading(true)
-    Promise.all(zones.map((zone) => api.currentReading(farm.id, zone.id, date)))
-      .then((readings) => {
+    api.currentReadings(farm.id, date)
+      .then((byZone) => {
         if (!current) return
+        const readings = zones.map((zone) => byZone[zone.id])
         setValues((prev) => {
           const next: Record<string, ReadingValues> = {}
           zones.forEach((zone, i) => {
@@ -245,8 +246,9 @@ export function ZoneComparison({ farm, zones, locale }: { farm: Farm; zones: Zon
   useEffect(() => {
     let current = true
     setError('')
-    Promise.all(selected.map(async (zoneId) => [zoneId, await api.zoneSnapshots(farm.id, zoneId, 60)] as const))
-      .then((result) => { if (current) setHistories(Object.fromEntries(result)) })
+    const load = selected.length === 0 ? Promise.resolve<Record<string, Snapshot[]>>({}) : api.farmSnapshots(farm.id, 60)
+    load
+      .then((byZone) => { if (current) setHistories(Object.fromEntries(selected.map((id) => [id, byZone[id] ?? []]))) })
       .catch((e: unknown) => { if (current) setError(errorMessage(e)) })
     return () => { current = false }
   }, [farm.id, selected])
diff --git a/frontend/src/components/IncompleteQueue.test.tsx b/frontend/src/components/IncompleteQueue.test.tsx
index 9d3df695..6fb79623 100644
--- a/frontend/src/components/IncompleteQueue.test.tsx
+++ b/frontend/src/components/IncompleteQueue.test.tsx
@@ -5,8 +5,8 @@ import { describe, expect, it, vi } from 'vitest'
 import type { Farm, ZoneSummary } from '../types/api'
 
 const api = vi.hoisted(() => ({
-  currentReading: vi.fn(), irrigationPlans: vi.fn(), workOrders: vi.fn(),
-  zoneSnapshots: vi.fn(), cropStageTimeline: vi.fn(),
+  currentReadings: vi.fn(), irrigationPlans: vi.fn(), workOrders: vi.fn(),
+  farmSnapshots: vi.fn(), cropStageTimeline: vi.fn(),
 }))
 vi.mock('../api/client', async (original) => ({ ...(await original<object>()), api }))
 const { default: IncompleteQueue } = await import('./IncompleteQueue')
@@ -17,13 +17,13 @@ const farm = (id: string, name: string) => ({ id, name, timezone: 'Asia/Jakarta'
 
 describe('IncompleteQueue', () => {
   it('lists zones without a reading and says when a farm failed', async () => {
-    api.currentReading.mockResolvedValue(null)
+    api.currentReadings.mockResolvedValue({})
     api.irrigationPlans.mockImplementation(async (farmId: string) => {
       if (farmId === 'f2') throw new Error('boom')
       return []
     })
     api.workOrders.mockResolvedValue([])
-    api.zoneSnapshots.mockResolvedValue([])
+    api.farmSnapshots.mockResolvedValue({})
     api.cropStageTimeline.mockResolvedValue([])
     const zones = [{ id: 'z1', farmId: 'f1', code: 'Z-01', name: 'North' } as ZoneSummary]
     const host = document.body.appendChild(document.createElement('div'))
diff --git a/frontend/src/components/IncompleteQueue.tsx b/frontend/src/components/IncompleteQueue.tsx
index f7aabb38..f6474cbd 100644
--- a/frontend/src/components/IncompleteQueue.tsx
+++ b/frontend/src/components/IncompleteQueue.tsx
@@ -26,13 +26,13 @@ export default function IncompleteQueue({ farms, zones, locale, onOpenZone, onNa
     loadPerFarm(farms, async (farm) => {
       const own = zones.filter((zone) => zone.farmId === farm.id)
       const [readings, plans, tasks, histories, stages] = await Promise.all([
-        Promise.all(own.map(async (zone) => [zone.id, await api.currentReading(farm.id, zone.id, today.get(farm.id)!)] as const)),
+        api.currentReadings(farm.id, today.get(farm.id)!).then((byZone) => own.map((zone) => [zone.id, byZone[zone.id]] as const)),
         api.irrigationPlans(farm.id).then((items) =>
           items.filter((item) => item.status === 'pending_approval').map((plan) => ({ farmId: farm.id, plan }))),
         api.workOrders(farm.id).then((items) =>
           items.filter((item) => item.dueDate != null && item.dueDate < today.get(farm.id)! && ['assigned', 'in_progress'].includes(item.status))
             .map((order) => ({ farmId: farm.id, order }))),
-        Promise.all(own.map(async (zone) => [zone.id, await api.zoneSnapshots(farm.id, zone.id, 30)] as const)),
+        api.farmSnapshots(farm.id, 30).then((byZone) => own.map((zone) => [zone.id, byZone[zone.id] ?? []] as const)),
         api.cropStageTimeline(farm.id),
       ])
       return { farmId: farm.id, readings, plans, tasks, histories, stages }
diff --git a/frontend/src/components/OperationsPages.tsx b/frontend/src/components/OperationsPages.tsx
index 4a855240..08ba03eb 100644
--- a/frontend/src/components/OperationsPages.tsx
+++ b/frontend/src/components/OperationsPages.tsx
@@ -319,12 +319,13 @@ export function IrrigationPage({ farm, zones, locale, onChanged }: {
   const load = useCallback(async () => {
     const [planRows, eventRows, lineRows, histories] = await Promise.all([
       api.irrigationPlans(farm.id), api.irrigationEvents(farm.id), api.irrigationLines(farm.id),
-      Promise.all(zones.map((zone) => api.zoneSnapshots(farm.id, zone.id, 30))),
+      api.farmSnapshots(farm.id, 30),
     ])
     setPlans(planRows); setEvents(eventRows); setLines(lineRows)
-    setAdvice(Object.fromEntries(zones.map((zone, i) => [
-      zone.id, recommendation(histories[i].find((snapshot) => snapshot.latestAccepted) ?? histories[i][0]),
-    ])))
+    setAdvice(Object.fromEntries(zones.map((zone) => {
+      const history = histories[zone.id] ?? []
+      return [zone.id, recommendation(history.find((snapshot) => snapshot.latestAccepted) ?? history[0])]
+    })))
   }, [farm.id, zones])
   useEffect(() => {
     let current = true
```

## Verification

The backend compiles. The affected tests pass: company analytics, shared space cost, inventory, stock count math, attachment, finance API and loss. A new `BatchedReadApiTest` covers the new stock count and layer label queries against the dev database.

Some first runs failed on the shared dev database (connection limit, one deadlock, one crashed test process); the same classes passed on rerun. The full suite was not run, and speed was not measured.

For issues 5 and 6: `FarmBatchReadApiTest` checks that the farm-wide routes return the same rows as the per-zone routes, the fauna ration, contract and OpenAPI tests pass, and the web app builds and passes its 685 tests. The pages were not checked in a browser.

One ration test, on pen heat, also failed on the old code: its sensor was never attached to the pen. The test now attaches it and passes.
