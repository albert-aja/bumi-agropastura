package com.bumi.agropastura.harvest;

import com.bumi.agropastura.dto.ApiDtos.AnomalyAlertDto;
import com.bumi.agropastura.dto.FieldOpsDtos.AttachmentRefDto;
import com.bumi.agropastura.harvest.HarvestDtos.*;
import com.bumi.agropastura.service.RunService;
import com.bumi.agropastura.mapper.AnomalyAlertMapper;
import com.bumi.agropastura.entity.AnomalyAlert;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.*;

/** Read queries for the supervisor Harvest Check page (fixed query count, no N+1). */
@Service
@RequiredArgsConstructor
public class HarvestQueryService {

    private static final int MAX_DAYS = 92;
    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {};
    private static final TypeReference<List<Map<String, Object>>> LIST_MAP = new TypeReference<>() {};

    private final JdbcTemplate jdbc;
    private final HarvestJobs jobs;
    private final AnomalyAlertMapper alerts;
    private final ObjectMapper json;

    public ReconciliationDto reconciliation(UUID farmId, LocalDate from, LocalDate to) {
        if (from.isAfter(to)) {
            throw new IllegalArgumentException("from must be on or before to");
        }
        if (ChronoUnit.DAYS.between(from, to) + 1 > MAX_DAYS) {
            throw new IllegalArgumentException("date range must be at most " + MAX_DAYS + " days");
        }

        LocalDate start = jobs.startDate(farmId);

        // 1. Current loads in range
        List<LoadRow> loadRows = jdbc.query("""
                select l.id, l.root_id, l.plate, l.driver_name, l.loaded_at
                  from current_truck_loads l join farms f on f.id = l.farm_id
                 where l.farm_id = ?
                   and (l.loaded_at at time zone f.timezone)::date between ? and ?
                 order by l.loaded_at desc, l.id""",
                (rs, i) -> new LoadRow(
                        rs.getObject("id", UUID.class),
                        rs.getObject("root_id", UUID.class),
                        rs.getString("plate"),
                        rs.getString("driver_name"),
                        rs.getTimestamp("loaded_at").toInstant().atOffset(ZoneOffset.UTC)),
                farmId, Date.valueOf(from), Date.valueOf(to));

        Map<UUID, List<LoadLine>> linesByLoad = new HashMap<>();
        if (!loadRows.isEmpty()) {
            jdbc.query("""
                    select x.load_id, x.zone_id, x.bunches
                      from truck_load_lines x
                      join current_truck_loads l on l.id = x.load_id
                      join farms f on f.id = l.farm_id
                     where l.farm_id = ?
                       and (l.loaded_at at time zone f.timezone)::date between ? and ?
                     order by x.zone_id""",
                    rs -> {
                        linesByLoad.computeIfAbsent(rs.getObject("load_id", UUID.class), k -> new ArrayList<>())
                                .add(new LoadLine(rs.getObject("zone_id", UUID.class), rs.getInt("bunches")));
                    }, farmId, Date.valueOf(from), Date.valueOf(to));
        }

        // 2. Current tickets for loads in range
        Map<UUID, TicketRow> ticketsByLoadRoot = new HashMap<>();
        Set<UUID> ticketRoots = new LinkedHashSet<>();
        if (!loadRows.isEmpty()) {
            jdbc.query("""
                    select t.id, t.root_id, t.load_root_id, t.mill_id, m.name as mill_name, t.ticket_no,
                           t.gross_kg, t.tare_kg, t.net_kg, t.deduction_kg, t.weighed_at
                      from current_mill_tickets t
                      join mills m on m.id = t.mill_id
                      join current_truck_loads l on l.root_id = t.load_root_id and l.farm_id = t.farm_id
                      join farms f on f.id = l.farm_id
                     where t.farm_id = ?
                       and (l.loaded_at at time zone f.timezone)::date between ? and ?""",
                    rs -> {
                        UUID rootId = rs.getObject("root_id", UUID.class);
                        ticketRoots.add(rootId);
                        ticketsByLoadRoot.put(rs.getObject("load_root_id", UUID.class), new TicketRow(
                                rs.getObject("id", UUID.class),
                                rootId,
                                rs.getObject("mill_id", UUID.class),
                                rs.getString("mill_name"),
                                rs.getString("ticket_no"),
                                rs.getBigDecimal("gross_kg"),
                                rs.getBigDecimal("tare_kg"),
                                rs.getBigDecimal("net_kg"),
                                rs.getBigDecimal("deduction_kg"),
                                rs.getTimestamp("weighed_at").toInstant().atOffset(ZoneOffset.UTC)));
                    }, farmId, Date.valueOf(from), Date.valueOf(to));
        }

        // 3. Photos across entire ticket root_id chain (so original photo stays visible after correction)
        Map<UUID, List<AttachmentRefDto>> photosByTicketRoot = new HashMap<>();
        if (!ticketRoots.isEmpty()) {
            jdbc.query("""
                    select t.root_id, a.id, a.file_name, a.content_type, a.byte_size
                      from attachments a
                      join mill_tickets t on t.id = a.subject_id and t.farm_id = a.farm_id
                      join current_truck_loads l on l.root_id = t.load_root_id and l.farm_id = t.farm_id
                      join farms f on f.id = l.farm_id
                     where a.farm_id = ? and a.subject_type = 'mill_ticket' and a.status = 'complete'
                       and (l.loaded_at at time zone f.timezone)::date between ? and ?
                     order by a.completed_at, a.id""",
                    rs -> {
                        photosByTicketRoot.computeIfAbsent(rs.getObject("root_id", UUID.class), k -> new ArrayList<>())
                                .add(new AttachmentRefDto(
                                        rs.getObject("id", UUID.class),
                                        rs.getString("file_name"),
                                        rs.getString("content_type"),
                                        rs.getLong("byte_size")));
                    }, farmId, Date.valueOf(from), Date.valueOf(to));
        }

        // 3b. Grading rows for all listed current tickets in one query
        Map<UUID, List<GradingLine>> gradingByTicket = new HashMap<>();
        if (!ticketsByLoadRoot.isEmpty()) {
            jdbc.query("""
                    select g.ticket_id, g.reason, g.kg, g.percent
                      from mill_ticket_gradings g
                      join current_mill_tickets t on t.id = g.ticket_id and t.farm_id = g.farm_id
                      join current_truck_loads l on l.root_id = t.load_root_id and l.farm_id = t.farm_id
                      join farms f on f.id = l.farm_id
                     where g.farm_id = ?
                       and (l.loaded_at at time zone f.timezone)::date between ? and ?
                     order by g.ticket_id, g.reason""",
                    rs -> {
                        gradingByTicket.computeIfAbsent(rs.getObject("ticket_id", UUID.class), k -> new ArrayList<>())
                                .add(new GradingLine(
                                        rs.getString("reason"),
                                        rs.getBigDecimal("kg"),
                                        rs.getBigDecimal("percent")));
                    }, farmId, Date.valueOf(from), Date.valueOf(to));
        }

        // 4. Latest accepted calculation results for trips & blocks
        Map<UUID, Map<String, Object>> tripOutputs = new HashMap<>();
        Map<UUID, Map<String, Object>> tripFlags = new HashMap<>();
        Map<UUID, Map<String, Object>> blockOutputs = new HashMap<>();
        jdbc.query("""
                select module_key, subject_id, outputs::text, flags::text
                  from calculation_results
                 where farm_id = ? and is_latest_accepted = true
                   and module_key in ('harvest.trip', 'harvest.block')
                 order by period_end asc, created_at asc""",
                rs -> {
                    String mod = rs.getString(1);
                    UUID subjectId = rs.getObject(2, UUID.class);
                    Map<String, Object> out = parseMap(rs.getString(3));
                    if ("harvest.trip".equals(mod)) {
                        tripOutputs.put(subjectId, out);
                        tripFlags.put(subjectId, parseMap(rs.getString(4)));
                    } else {
                        blockOutputs.put(subjectId, out);
                    }
                }, farmId);

        // 5. Pending jobs (calculating flag)
        Set<UUID> calculatingTrips = new HashSet<>();
        Set<UUID> calculatingBlocks = new HashSet<>();
        jdbc.query("""
                select module_key, subject_id from calc_jobs
                 where farm_id = ? and status in ('pending', 'running')
                   and module_key in ('harvest.trip', 'harvest.block')""",
                rs -> {
                    String mod = rs.getString(1);
                    UUID subjectId = rs.getObject(2, UUID.class);
                    if ("harvest.trip".equals(mod)) calculatingTrips.add(subjectId);
                    else calculatingBlocks.add(subjectId);
                }, farmId);

        // 6. Live harvest alerts grouped by subject (from dedup_key prefix)
        Map<UUID, List<AnomalyAlertDto>> alertsBySubject = new HashMap<>();
        for (AnomalyAlert a : alerts.selectList(new LambdaQueryWrapper<AnomalyAlert>()
                .eq(AnomalyAlert::getFarmId, farmId)
                .in(AnomalyAlert::getStatus, "OPEN", "ACKNOWLEDGED")
                .apply("code like 'HARVEST\\_%'")
                .orderByDesc(AnomalyAlert::getLastSeenDate))) {
            UUID subjectId = subjectFromDedup(a.getDedupKey());
            if (subjectId != null) {
                alertsBySubject.computeIfAbsent(subjectId, k -> new ArrayList<>()).add(RunService.toDto(a));
            }
        }

        // Build trips
        List<TripDto> trips = new ArrayList<>(loadRows.size());
        for (LoadRow l : loadRows) {
            TicketRow t = ticketsByLoadRoot.get(l.rootId());
            TruckLoadDto loadDto = new TruckLoadDto(l.id(), l.rootId(), l.plate(), l.driverName(),
                    l.loadedAt(), linesByLoad.getOrDefault(l.id(), List.of()), t != null);
            TicketDto ticketDto = t == null ? null : new TicketDto(
                    t.id(), t.millId(), t.millName(), t.ticketNo(), t.grossKg(), t.tareKg(), t.netKg(),
                    t.deductionKg(), t.weighedAt(),
                    photosByTicketRoot.getOrDefault(t.rootId(), List.of()),
                    gradingByTicket.getOrDefault(t.id(), List.of()));
            Map<String, Object> out = tripOutputs.getOrDefault(l.rootId(), Map.of());
            Map<String, Object> flags = tripFlags.getOrDefault(l.rootId(), Map.of());
            Object provObj = out.get("provenance");
            Map<?, ?> prov = provObj instanceof Map<?, ?> m ? m : Map.of();
            String comparison = Objects.toString(out.get("comparison"), t == null ? "no_ticket" : "no_bunch_weight");
            Double expectedKg = asDouble(out.get("expectedKg"));
            Double gapPct = asDouble(out.get("gapPct"));
            boolean beyondLimit = flags.get("alertCodes") instanceof Collection<?> codes
                    && codes.contains("HARVEST_WEIGHT_GAP");
            boolean weighedBeforeLoaded = Boolean.TRUE.equals(prov.get("weighedBeforeLoaded"))
                    || Boolean.TRUE.equals(out.get("weighedBeforeLoaded"));
            boolean excluded = prov.get("excluded") != null || out.get("excluded") != null;
            if ("voided".equals(comparison) && excluded) {
                comparison = "excluded";
                expectedKg = null;
                gapPct = null;
                beyondLimit = false;
            }
            List<AnomalyAlertDto> tripAlerts = alertsBySubject.getOrDefault(l.rootId(), List.of());
            if (tripAlerts.stream().anyMatch(a -> "HARVEST_WEIGHT_GAP".equals(a.code()))) {
                beyondLimit = true;
            }
            trips.add(new TripDto(l.rootId(), loadDto, ticketDto, comparison, expectedKg, gapPct,
                    beyondLimit, calculatingTrips.contains(l.rootId()), weighedBeforeLoaded, tripAlerts));
        }

        // Build blocks (as of now)
        List<BlockDto> blocks = jdbc.query("""
                select id, code from zones
                 where farm_id = ? and is_active = true
                 order by code""",
                (rs, i) -> {
                    UUID zId = rs.getObject("id", UUID.class);
                    String code = rs.getString("code");
                    Map<String, Object> out = blockOutputs.getOrDefault(zId, Map.of());
                    double harvested = asDoubleOrZero(out.get("harvested"));
                    double loaded = asDoubleOrZero(out.get("loaded"));
                    double writtenOff = asDoubleOrZero(out.get("writtenOff"));
                    double waiting = asDoubleOrZero(out.get("waiting"));
                    LocalDate oldest = parseDate(out.get("oldestWaitingDate"));
                    List<LocalDate> notCompared = parseDates(out.get("notComparedDays"));
                    return new BlockDto(zId, code, harvested, loaded, writtenOff, waiting, oldest,
                            notCompared, calculatingBlocks.contains(zId),
                            alertsBySubject.getOrDefault(zId, List.of()));
                }, farmId);

        // Current harvest reports in range
        List<HarvestReportDto> reports = jdbc.query("""
                select r.id, r.zone_id, r.quantity, r.uom, r.grade, r.note, r.observed_at
                  from current_harvest_reports r join farms f on f.id = r.farm_id
                 where r.farm_id = ?
                   and (r.observed_at at time zone f.timezone)::date between ? and ?
                 order by r.observed_at desc, r.id""",
                (rs, i) -> new HarvestReportDto(
                        rs.getObject("id", UUID.class),
                        rs.getObject("zone_id", UUID.class),
                        rs.getBigDecimal("quantity"),
                        rs.getString("uom"),
                        rs.getString("grade"),
                        rs.getString("note"),
                        rs.getTimestamp("observed_at").toInstant().atOffset(ZoneOffset.UTC)),
                farmId, Date.valueOf(from), Date.valueOf(to));

        return new ReconciliationDto(start, trips, blocks, reports);
    }

    public TripHistoryDto history(UUID farmId, UUID rootId) {
        Integer exists = jdbc.queryForObject(
                "select count(*) from truck_loads where id = ? and root_id = ? and farm_id = ?",
                Integer.class, rootId, rootId, farmId);
        if (exists == null || exists == 0) {
            throw new AccessDeniedException("access denied");
        }

        List<Change> loadChanges = jdbc.query("""
                select l.id, l.created_at, p.display_name, l.voided,
                       l.plate, l.driver_name, l.loaded_at, l.corrects_id
                  from truck_loads l
                  left join user_profiles p on p.user_id = l.recorded_by
                 where l.farm_id = ? and l.root_id = ?
                 order by l.created_at asc, l.id asc""",
                (rs, i) -> {
                    Map<String, Object> vals = new LinkedHashMap<>();
                    vals.put("plate", rs.getString("plate"));
                    vals.put("driverName", rs.getString("driver_name"));
                    vals.put("loadedAt", rs.getTimestamp("loaded_at").toInstant().atOffset(ZoneOffset.UTC).toString());
                    if (rs.getObject("corrects_id") != null) vals.put("correctsId", rs.getObject("corrects_id").toString());
                    return new Change(
                            rs.getObject("id", UUID.class),
                            rs.getTimestamp("created_at").toInstant().atOffset(ZoneOffset.UTC),
                            rs.getString("display_name"),
                            rs.getBoolean("voided"),
                            vals);
                }, farmId, rootId);

        Map<UUID, List<GradingLine>> historyGrading = new HashMap<>();
        jdbc.query("""
                select g.ticket_id, g.reason, g.kg, g.percent
                  from mill_ticket_gradings g
                  join mill_tickets t on t.id = g.ticket_id and t.farm_id = g.farm_id
                 where g.farm_id = ? and t.load_root_id = ?
                 order by g.ticket_id, g.reason""",
                rs -> {
                    historyGrading.computeIfAbsent(rs.getObject("ticket_id", UUID.class), k -> new ArrayList<>())
                            .add(new GradingLine(rs.getString("reason"), rs.getBigDecimal("kg"), rs.getBigDecimal("percent")));
                }, farmId, rootId);

        List<Change> ticketChanges = jdbc.query("""
                select t.id, t.created_at, p.display_name, t.voided,
                       t.mill_id, m.name as mill_name, t.ticket_no,
                       t.gross_kg, t.tare_kg, t.net_kg, t.deduction_kg, t.weighed_at, t.corrects_id
                  from mill_tickets t
                  join mills m on m.id = t.mill_id
                  left join user_profiles p on p.user_id = t.recorded_by
                 where t.farm_id = ? and t.load_root_id = ?
                 order by t.created_at asc, t.id asc""",
                (rs, i) -> {
                    UUID tId = rs.getObject("id", UUID.class);
                    Map<String, Object> vals = new LinkedHashMap<>();
                    vals.put("millId", rs.getObject("mill_id").toString());
                    vals.put("millName", rs.getString("mill_name"));
                    vals.put("ticketNo", rs.getString("ticket_no"));
                    vals.put("grossKg", rs.getBigDecimal("gross_kg"));
                    vals.put("tareKg", rs.getBigDecimal("tare_kg"));
                    vals.put("netKg", rs.getBigDecimal("net_kg"));
                    if (rs.getBigDecimal("deduction_kg") != null) vals.put("deductionKg", rs.getBigDecimal("deduction_kg"));
                    vals.put("weighedAt", rs.getTimestamp("weighed_at").toInstant().atOffset(ZoneOffset.UTC).toString());
                    if (rs.getObject("corrects_id") != null) vals.put("correctsId", rs.getObject("corrects_id").toString());
                    List<GradingLine> gRows = historyGrading.getOrDefault(tId, List.of());
                    if (!gRows.isEmpty()) vals.put("grading", gRows);
                    return new Change(
                            tId,
                            rs.getTimestamp("created_at").toInstant().atOffset(ZoneOffset.UTC),
                            rs.getString("display_name"),
                            rs.getBoolean("voided"),
                            vals);
                }, farmId, rootId);

        String traceRaw = jdbc.query("""
                select calculation_trace_json::text from calculation_results
                 where farm_id = ? and module_key = 'harvest.trip' and subject_id = ? and is_latest_accepted = true
                 order by period_end desc, created_at desc limit 1""",
                rs -> rs.next() ? rs.getString(1) : null, farmId, rootId);

        return new TripHistoryDto(loadChanges, ticketChanges, parseListMap(traceRaw));
    }

    private Map<String, Object> parseMap(String raw) {
        if (raw == null || raw.isBlank()) return Map.of();
        try { return json.readValue(raw, MAP); } catch (Exception e) { return Map.of(); }
    }

    private List<Map<String, Object>> parseListMap(String raw) {
        if (raw == null || raw.isBlank()) return List.of();
        try { return json.readValue(raw, LIST_MAP); } catch (Exception e) { return List.of(); }
    }

    private static UUID subjectFromDedup(String dedupKey) {
        if (dedupKey == null) return null;
        int colon = dedupKey.indexOf(':');
        if (colon <= 0) return null;
        try { return UUID.fromString(dedupKey.substring(0, colon)); } catch (IllegalArgumentException e) { return null; }
    }

    private static Double asDouble(Object v) {
        if (v instanceof Number n) return n.doubleValue();
        if (v instanceof String s) {
            try { return Double.parseDouble(s); } catch (NumberFormatException ignored) { return null; }
        }
        return null;
    }

    private static double asDoubleOrZero(Object v) {
        Double d = asDouble(v);
        return d == null ? 0.0 : d;
    }

    private static LocalDate parseDate(Object v) {
        if (v == null) return null;
        try { return LocalDate.parse(v.toString()); } catch (Exception e) { return null; }
    }

    private static List<LocalDate> parseDates(Object v) {
        if (!(v instanceof Collection<?> col)) return List.of();
        List<LocalDate> out = new ArrayList<>();
        for (Object item : col) {
            LocalDate d = parseDate(item);
            if (d != null) out.add(d);
        }
        return out;
    }

    private record LoadRow(UUID id, UUID rootId, String plate, String driverName, OffsetDateTime loadedAt) {}

    private record TicketRow(UUID id, UUID rootId, UUID millId, String millName, String ticketNo,
                             BigDecimal grossKg, BigDecimal tareKg, BigDecimal netKg, BigDecimal deductionKg,
                             OffsetDateTime weighedAt) {}
}
