package com.bumi.agropastura.harvest;

import com.bumi.agropastura.harvest.HarvestDtos.*;
import com.bumi.agropastura.mapper.LockMapper;
import com.bumi.agropastura.service.ConflictException;
import com.bumi.agropastura.service.WorkOrderService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.Normalizer;
import java.time.ZoneOffset;
import java.util.*;

/**
 * Truck loads and mill tickets, and the rules every correction follows. A correction is a new row that names the one
 * it replaces; a void is a correction with {@code voided}. The device-made id makes a resend a no-op.
 */
@Service
@RequiredArgsConstructor
public class HarvestRecordService {

    /** Days of loads listed, today included. */
    private static final int LIST_DAYS = 30;

    private final JdbcTemplate jdbc;
    private final LockMapper lock;
    private final HarvestJobs jobs;

    @Transactional
    public UUID addLoad(UUID farmId, TruckLoadRequest r, UUID user) {
        lock(farmId);
        if (isResend("truck_loads", r.id(), farmId, user)) return r.id();
        boolean voided = requireCorrectable("truck_loads", r.correctsId(), r.voided(), farmId);
        if (r.lines().stream().map(LoadLine::zoneId).distinct().count() < r.lines().size()) {
            throw new IllegalArgumentException("the same block is listed twice");
        }

        UUID root = r.id();
        Set<UUID> zones = new LinkedHashSet<>();
        if (r.correctsId() != null) {
            root = rootOf("truck_loads", r.correctsId(), farmId);
            zones.addAll(jdbc.queryForList("select zone_id from truck_load_lines where load_id = ?",
                    UUID.class, r.correctsId()));
        }
        jdbc.update("insert into truck_loads (id, farm_id, root_id, plate, driver_name, loaded_at, corrects_id,"
                        + " voided, recorded_by) values (?,?,?,?,?,?,?,?,?)",
                r.id(), farmId, root, r.plate().strip(), r.driverName().strip(),
                WorkOrderService.deviceTime(r.loadedAt()), r.correctsId(), voided, user);
        for (LoadLine line : r.lines()) {
            jdbc.update("insert into truck_load_lines (load_id, farm_id, zone_id, bunches, recorded_by)"
                    + " values (?,?,?,?,?)", r.id(), farmId, line.zoneId(), line.bunches(), user);
            zones.add(line.zoneId());
        }
        jobs.trip(farmId, root);
        zones.forEach(zone -> jobs.block(farmId, zone));
        return r.id();
    }

    @Transactional
    public UUID addTicket(UUID farmId, MillTicketRequest r, UUID user) {
        lock(farmId);
        if (isResend("mill_tickets", r.id(), farmId, user)) return r.id();
        boolean voided = requireCorrectable("mill_tickets", r.correctsId(), r.voided(), farmId);
        UUID loadRoot = rootOf("truck_loads", r.loadId(), farmId);
        requireInFarm("mills", r.millId(), farmId);
        if (r.grossKg().compareTo(r.tareKg()) <= 0) {
            throw new IllegalArgumentException("gross weight must be more than empty weight");
        }
        if (r.deductionKg() != null && r.deductionKg().compareTo(r.grossKg().subtract(r.tareKg())) > 0) {
            throw new IllegalArgumentException("deduction must not be more than net weight");
        }
        List<GradingLine> grading = r.grading() == null ? List.of() : r.grading();
        if (!voided && !grading.isEmpty()) {
            long uniqueReasons = grading.stream().map(GradingLine::reason).distinct().count();
            if (uniqueReasons < grading.size()) {
                throw new IllegalArgumentException("the same grading reason is listed twice");
            }
            java.math.BigDecimal sum = grading.stream()
                    .map(GradingLine::kg)
                    .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);
            if (r.deductionKg() == null || sum.compareTo(r.deductionKg()) != 0) {
                throw new IllegalArgumentException("grading rows must add up to the deduction");
            }
        }
        String ticketNo = ticketNumber(r.ticketNo());
        if (!voided) requireFree(farmId, loadRoot, r.millId(), ticketNo, r.correctsId(), r.splitSequence());

        UUID root = r.id();
        UUID oldLoadRoot = loadRoot;
        if (r.correctsId() != null) {
            root = rootOf("mill_tickets", r.correctsId(), farmId);
            oldLoadRoot = jdbc.queryForObject("select load_root_id from mill_tickets where id = ?",
                    UUID.class, r.correctsId());
        }
        int inserted = jdbc.update("insert into mill_tickets (id, farm_id, root_id, load_root_id, mill_id, ticket_no, gross_kg,"
                        + " tare_kg, deduction_kg, weighed_at, corrects_id, voided, recorded_by, created_at, split_sequence)"
                        + " values (?,?,?,?,?,?,?,?,?,?,?,?,?,clock_timestamp(),?)",
                r.id(), farmId, root, loadRoot, r.millId(), ticketNo, r.grossKg(), r.tareKg(), r.deductionKg(),
                WorkOrderService.deviceTime(r.weighedAt()), r.correctsId(), voided, user, r.splitSequence());
        if (inserted > 0 && !voided && !grading.isEmpty()) {
            for (GradingLine g : grading) {
                jdbc.update("insert into mill_ticket_gradings (ticket_id, farm_id, reason, kg, percent, recorded_by)"
                        + " values (?,?,?,?,?,?)", r.id(), farmId, g.reason(), g.kg(), g.percent(), user);
            }
        }
        jobs.trip(farmId, loadRoot);
        if (!oldLoadRoot.equals(loadRoot)) jobs.trip(farmId, oldLoadRoot);
        return r.id();
    }

    /** Newest first. {@code openOnly} gives every current load without a ticket, however old. */
    public List<TruckLoadDto> loads(UUID farmId, boolean openOnly) {
        return loadsPage(farmId, openOnly, com.bumi.agropastura.dto.PageResponse.MAX_LIMIT, 0).items();
    }

    public com.bumi.agropastura.dto.PageResponse<TruckLoadDto> loadsPage(
            UUID farmId, boolean openOnly, int limit, int offset) {
        int safeLimit = com.bumi.agropastura.dto.PageResponse.clampLimit(limit);
        int safeOffset = com.bumi.agropastura.dto.PageResponse.clampOffset(offset);
        String ticketed = "exists (select 1 from current_mill_tickets t where t.load_root_id = l.root_id)";
        String from = " from current_truck_loads l join farms f on f.id = l.farm_id where l.farm_id = ?"
                + (openOnly ? " and not " + ticketed : " and (l.loaded_at at time zone f.timezone)::date >= ?::date");
        Object[] args = openOnly ? new Object[]{farmId}
                : new Object[]{farmId, jobs.today(farmId).minusDays(LIST_DAYS - 1)};
        Long totalObj = jdbc.queryForObject("select count(*)" + from, Long.class, args);
        long total = totalObj == null ? 0L : totalObj;

        Object[] dataArgs = openOnly
                ? new Object[]{farmId, safeLimit, safeOffset}
                : new Object[]{farmId, jobs.today(farmId).minusDays(LIST_DAYS - 1), safeLimit, safeOffset};
        List<TruckLoadDto> rows = jdbc.query("select l.id, l.root_id, l.plate, l.driver_name, l.loaded_at, " + ticketed
                        + " as has_ticket" + from + " order by l.loaded_at desc, l.id limit ? offset ?",
                (rs, i) -> {
                    UUID id = rs.getObject("id", UUID.class);
                    return new TruckLoadDto(id, rs.getObject("root_id", UUID.class), rs.getString("plate"),
                            rs.getString("driver_name"),
                            rs.getTimestamp("loaded_at").toInstant().atOffset(ZoneOffset.UTC),
                            List.of(), rs.getBoolean("has_ticket"));
                }, dataArgs);
        if (!rows.isEmpty()) {
            List<UUID> ids = rows.stream().map(TruckLoadDto::id).toList();
            String placeholders = String.join(",", Collections.nCopies(ids.size(), "?"));
            Map<UUID, List<LoadLine>> lines = new HashMap<>();
            jdbc.query("select x.load_id, x.zone_id, x.bunches from truck_load_lines x"
                            + " where x.load_id in (" + placeholders + ") order by x.zone_id",
                    rs -> {
                        lines.computeIfAbsent(rs.getObject("load_id", UUID.class), k -> new ArrayList<>())
                                .add(new LoadLine(rs.getObject("zone_id", UUID.class), rs.getInt("bunches")));
                    }, ids.toArray());
            rows = rows.stream().map(r -> new TruckLoadDto(r.id(), r.rootId(), r.plate(), r.driverName(),
                    r.loadedAt(), lines.getOrDefault(r.id(), List.of()), r.hasTicket())).toList();
        }
        return com.bumi.agropastura.dto.PageResponse.of(rows, safeLimit, safeOffset, total);
    }

    /**
     * Checks a write that may be a correction and returns whether it voids. {@code corrects_id} is not farm-scoped on
     * every table, so the farm is checked here. A voided record is final: reviving it could bring back a ticket
     * number that has been used again since.
     */
    public boolean requireCorrectable(String table, UUID correctsId, Boolean voided, UUID farmId) {
        if (correctsId == null) {
            if (Boolean.TRUE.equals(voided)) throw new IllegalArgumentException("only a correction can void a record");
            return false;
        }
        requireInFarm(table, correctsId, farmId);
        if (exists("select 1 from " + table + " where corrects_id = ?", correctsId)) {
            throw new ConflictException("this record was already corrected; correct the latest version");
        }
        if (exists("select 1 from " + table + " where id = ? and voided", correctsId)) {
            throw new ConflictException("this record was cancelled");
        }
        return Boolean.TRUE.equals(voided);
    }

    /** True when this user already stored this id on this farm; any other use of the id is a conflict. */
    public boolean isResend(String table, UUID id, UUID farmId, UUID user) {
        List<Boolean> same = jdbc.queryForList(
                "select farm_id = ? and recorded_by = ? from " + table + " where id = ?",
                Boolean.class, farmId, user, id);
        if (same.isEmpty()) return false;
        if (!same.get(0)) throw new ConflictException("record id already used");
        return true;
    }

    public void lock(UUID farmId) {
        lock.lock(farmId + ":harvest");
    }

    /** Look-alike forms and invisible characters must not make one weighing count as two. */
    private static String ticketNumber(String typed) {
        String number = Normalizer.normalize(typed, Normalizer.Form.NFKC).replaceAll("\\p{Cf}", "").strip();
        if (number.isEmpty()) throw new IllegalArgumentException("ticket number is empty");
        return number;
    }

    /**
     * A load has 1 ticket by default, or up to 2 split tickets when {@code splitSequence} (1 or 2) is supplied.
     * A mill uses a ticket number once. Tickets of cancelled loads do not count.
     */
    private void requireFree(UUID farmId, UUID loadRoot, UUID millId, String ticketNo, UUID replaced,
                             Integer splitSequence) {
        if (!exists("select 1 from current_truck_loads where root_id = ?", loadRoot)) {
            throw new ConflictException("this load was cancelled");
        }
        String others = "select 1 from current_mill_tickets t where t.farm_id = ? and t.id is distinct from ?::uuid"
                + " and exists (select 1 from current_truck_loads l where l.root_id = t.load_root_id)";
        List<Integer> existingSeqs = jdbc.query(
                "select t.split_sequence from current_mill_tickets t where t.farm_id = ?"
                        + " and t.id is distinct from ?::uuid and t.load_root_id = ?"
                        + " and exists (select 1 from current_truck_loads l where l.root_id = t.load_root_id)",
                (rs, i) -> rs.getObject(1) == null ? null : rs.getInt(1),
                farmId, replaced, loadRoot);
        if (existingSeqs.size() >= 2) {
            throw new ConflictException("this load already has the maximum of 2 split tickets");
        }
        if (existingSeqs.size() == 1) {
            if (splitSequence == null) {
                throw new ConflictException("this load already has a ticket");
            }
            Integer existingSeq = existingSeqs.get(0);
            if (existingSeq != null && existingSeq.equals(splitSequence)) {
                throw new ConflictException("split sequence " + splitSequence + " is already used for this load");
            }
        }
        if (exists(others + " and t.mill_id = ? and lower(t.ticket_no) = lower(?)",
                farmId, replaced, millId, ticketNo)) {
            throw new ConflictException("this ticket number is already used for this mill");
        }
    }

    private void requireInFarm(String table, UUID id, UUID farmId) {
        if (!exists("select 1 from " + table + " where id = ? and farm_id = ?", id, farmId)) {
            throw new AccessDeniedException("access denied");
        }
    }

    private UUID rootOf(String table, UUID id, UUID farmId) {
        return jdbc.queryForList("select root_id from " + table + " where id = ? and farm_id = ?",
                        UUID.class, id, farmId).stream().findFirst()
                .orElseThrow(() -> new AccessDeniedException("access denied"));
    }

    private boolean exists(String query, Object... args) {
        return Boolean.TRUE.equals(jdbc.queryForObject("select exists (" + query + ")", Boolean.class, args));
    }
}
