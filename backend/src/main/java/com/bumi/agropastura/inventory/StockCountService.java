package com.bumi.agropastura.inventory;

import com.bumi.agropastura.inventory.InventoryDtos.AdjustmentRequest;
import com.bumi.agropastura.inventory.StockCountDtos.CountSheetLineDto;
import com.bumi.agropastura.inventory.StockCountDtos.PostCountRequest;
import com.bumi.agropastura.inventory.StockCountDtos.PostLineDecision;
import com.bumi.agropastura.inventory.StockCountDtos.StockCountDto;
import com.bumi.agropastura.inventory.StockCountDtos.StockCountLineDto;
import com.bumi.agropastura.inventory.StockCountDtos.StockCountLineInput;
import com.bumi.agropastura.inventory.StockCountDtos.StockCountRequest;
import com.bumi.agropastura.service.ConflictException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Physical counts: recorded blind, compared with the ledger, posted by a supervisor. */
@Service
@RequiredArgsConstructor
public class StockCountService {

    private final JdbcTemplate jdbc;
    private final InventoryService inventory;

    public List<CountSheetLineDto> countSheet(UUID farmId) {
        return jdbc.query("select b.id bin_id, b.code bin_code, lot.id lot_id, lot.lot_code, i.id item_id,"
                        + " i.name, i.uom_code, lot.expires_on from inv_ledger l"
                        + " join inv_lots lot on lot.id = l.lot_id join inv_items i on i.id = l.item_id"
                        + " join inv_bins b on b.id = l.bin_id where l.farm_id = ?"
                        + " group by b.id, b.code, lot.id, lot.lot_code, i.id, i.name, i.uom_code, lot.expires_on"
                        + " having sum(l.quantity) > 0 order by b.code, i.name, lot.lot_code",
                (rs, n) -> new CountSheetLineDto(rs.getObject("bin_id", UUID.class), rs.getString("bin_code"),
                        rs.getObject("lot_id", UUID.class), rs.getString("lot_code"),
                        rs.getObject("item_id", UUID.class), rs.getString("name"), rs.getString("uom_code"),
                        rs.getDate("expires_on") == null ? null : rs.getDate("expires_on").toLocalDate()),
                farmId);
    }

    @Transactional
    public StockCountDto submit(UUID farmId, UUID orgId, UUID user, StockCountRequest r, boolean showBook) {
        Integer existing = jdbc.queryForObject(
                "select count(*) from inv_stock_counts where id = ? and farm_id = ?", Integer.class, r.id(), farmId);
        if (existing != null && existing > 0) return get(farmId, r.id(), showBook);
        if (r.countedAt().isAfter(Instant.now().plus(5, ChronoUnit.MINUTES))) {
            throw new IllegalArgumentException("the count time is in the future");
        }
        require("select count(*) from inv_bins where id = ? and farm_id = ?", r.binId(), farmId);

        jdbc.update("insert into inv_stock_counts (id, organization_id, farm_id, bin_id, counted_at, notes,"
                        + " recorded_by) values (?,?,?,?,?,?,?)", r.id(), orgId, farmId, r.binId(),
                Timestamp.from(r.countedAt()), blankToNull(r.notes()), user);
        Set<UUID> lots = new HashSet<>();
        for (StockCountLineInput line : r.lines()) {
            String found = blankToNull(line.foundLotCode());
            if ((line.lotId() == null) == (found == null)) {
                throw new IllegalArgumentException("a line needs either a lot or the code found on the shelf");
            }
            if (line.lotId() != null) {
                require("select count(*) from inv_lots where id = ? and farm_id = ? and item_id = ?",
                        line.lotId(), farmId, line.itemId());
                if (!lots.add(line.lotId())) throw new IllegalArgumentException("a lot can be counted once");
            } else {
                require("select count(*) from inv_items where id = ? and organization_id = ?", line.itemId(), orgId);
            }
            jdbc.update("insert into inv_stock_count_lines (organization_id, farm_id, count_id, item_id, lot_id,"
                            + " found_lot_code, counted_qty) values (?,?,?,?,?,?,?)",
                    orgId, farmId, r.id(), line.itemId(), line.lotId(), found, line.countedQty());
        }
        return get(farmId, r.id(), showBook);
    }

    @Transactional(readOnly = true)
    public List<StockCountDto> list(UUID farmId, String status, boolean showBook) {
        List<Map<String, Object>> counts = jdbc.queryForList(COUNT_SELECT + " where c.farm_id = ?"
                + " and c.status = coalesce(?::text, c.status) order by c.counted_at desc limit 100",
                farmId, blankToNull(status));
        return assemble(farmId, counts, showBook);
    }

    private static final String COUNT_SELECT = "select c.*, b.code bin_code from inv_stock_counts c"
            + " join inv_bins b on b.id = c.bin_id";

    private record Line(UUID id, UUID itemId, String itemName, String uom, UUID lotId, String lotCode,
                        BigDecimal counted) {
    }

    private record Book(BigDecimal atCount, BigDecimal now, boolean moved, boolean countedAgain) {
        static final Book NONE = new Book(BigDecimal.ZERO, BigDecimal.ZERO, false, false);
    }

    /** One lot in a counted bin: its ledger totals and the names needed for a "not counted" row. */
    private record BinLot(UUID lotId, String lotCode, UUID itemId, String itemName, String uom, Book book) {
    }

    private Book book(UUID farmId, UUID binId, UUID lotId, Timestamp countedAt) {
        return jdbc.queryForObject("select coalesce(sum(quantity) filter (where created_at <= ?), 0) at_count,"
                        + " coalesce(sum(quantity), 0) now_qty,"
                        + " coalesce(bool_or(created_at > ?), false) moved,"
                        + " coalesce(bool_or(created_at > ? and reference_type = 'stock_count'), false) recounted"
                        + " from inv_ledger where farm_id = ? and bin_id = ? and lot_id = ?",
                (rs, n) -> new Book(rs.getBigDecimal("at_count"), rs.getBigDecimal("now_qty"),
                        rs.getBoolean("moved"), rs.getBoolean("recounted")),
                countedAt, countedAt, countedAt, farmId, binId, lotId);
    }

    private Map<UUID, List<Line>> lines(UUID farmId, List<UUID> countIds) {
        Map<UUID, List<Line>> out = new HashMap<>();
        jdbc.query("select l.count_id, l.id, l.item_id, i.name, i.uom_code, l.lot_id,"
                        + " coalesce(lot.lot_code, l.found_lot_code) lot_code, l.counted_qty"
                        + " from inv_stock_count_lines l join inv_items i on i.id = l.item_id"
                        + " left join inv_lots lot on lot.id = l.lot_id"
                        + " where l.farm_id = ? and l.count_id in (" + marks(countIds.size()) + ")"
                        + " order by i.name, lot_code",
                rs -> {
                    out.computeIfAbsent(rs.getObject("count_id", UUID.class), k -> new ArrayList<>())
                            .add(new Line(rs.getObject("id", UUID.class), rs.getObject("item_id", UUID.class),
                                    rs.getString("name"), rs.getString("uom_code"),
                                    rs.getObject("lot_id", UUID.class), rs.getString("lot_code"),
                                    rs.getBigDecimal("counted_qty")));
                }, farmAnd(farmId, countIds));
        return out;
    }

    /** Book quantity and applied correction of every posted line, keyed by line id. */
    private Map<UUID, BigDecimal[]> postings(UUID farmId, List<UUID> countIds) {
        Map<UUID, BigDecimal[]> posted = new HashMap<>();
        if (countIds.isEmpty()) return posted;
        jdbc.query("select p.line_id, p.book_qty, p.correction_qty, p.applied from inv_stock_count_postings p"
                        + " join inv_stock_count_lines l on l.id = p.line_id where l.farm_id = ? and l.count_id in ("
                        + marks(countIds.size()) + ")",
                rs -> {
                    posted.put(rs.getObject("line_id", UUID.class), new BigDecimal[]{rs.getBigDecimal("book_qty"),
                            rs.getBoolean("applied") ? rs.getBigDecimal("correction_qty") : BigDecimal.ZERO});
                }, farmAnd(farmId, countIds));
        return posted;
    }

    /** Ledger totals of every lot in each count's bin, as of that count. One query for all counts. */
    private Map<UUID, Map<UUID, BinLot>> books(UUID farmId, List<UUID> countIds) {
        Map<UUID, Map<UUID, BinLot>> out = new HashMap<>();
        jdbc.query("select c.id count_id, lot.id lot_id, lot.lot_code, i.id item_id, i.name, i.uom_code,"
                        + " coalesce(sum(l.quantity) filter (where l.created_at <= c.counted_at), 0) at_count,"
                        + " coalesce(sum(l.quantity), 0) now_qty,"
                        + " coalesce(bool_or(l.created_at > c.counted_at), false) moved,"
                        + " coalesce(bool_or(l.created_at > c.counted_at and l.reference_type = 'stock_count'),"
                        + " false) recounted"
                        + " from inv_stock_counts c"
                        + " join inv_ledger l on l.farm_id = c.farm_id and l.bin_id = c.bin_id"
                        + " join inv_lots lot on lot.id = l.lot_id join inv_items i on i.id = l.item_id"
                        + " where c.farm_id = ? and c.id in (" + marks(countIds.size()) + ")"
                        + " group by c.id, lot.id, lot.lot_code, i.id, i.name, i.uom_code"
                        + " order by i.name, lot.lot_code",
                rs -> {
                    UUID lotId = rs.getObject("lot_id", UUID.class);
                    out.computeIfAbsent(rs.getObject("count_id", UUID.class), k -> new LinkedHashMap<>())
                            .put(lotId, new BinLot(lotId, rs.getString("lot_code"),
                                    rs.getObject("item_id", UUID.class), rs.getString("name"),
                                    rs.getString("uom_code"),
                                    new Book(rs.getBigDecimal("at_count"), rs.getBigDecimal("now_qty"),
                                            rs.getBoolean("moved"), rs.getBoolean("recounted"))));
                }, farmAnd(farmId, countIds));
        return out;
    }

    private static String marks(int n) {
        return String.join(",", Collections.nCopies(n, "?"));
    }

    private static Object[] farmAnd(UUID farmId, List<UUID> ids) {
        List<Object> args = new ArrayList<>(ids.size() + 1);
        args.add(farmId);
        args.addAll(ids);
        return args.toArray();
    }

    public StockCountDto get(UUID farmId, UUID id, boolean showBook) {
        List<Map<String, Object>> found = jdbc.queryForList(COUNT_SELECT + " where c.farm_id = ? and c.id = ?",
                farmId, id);
        if (found.isEmpty()) throw new AccessDeniedException("access denied");
        return assemble(farmId, found, showBook).get(0);
    }

    /** Builds the views with a fixed number of queries, however many counts and lines there are. */
    private List<StockCountDto> assemble(UUID farmId, List<Map<String, Object>> counts, boolean showBook) {
        if (counts.isEmpty()) return List.of();
        List<UUID> ids = counts.stream().map(c -> (UUID) c.get("id")).toList();
        Map<UUID, List<Line>> lines = lines(farmId, ids);
        Map<UUID, BigDecimal[]> posted = postings(farmId, counts.stream()
                .filter(c -> "posted".equals(c.get("status"))).map(c -> (UUID) c.get("id")).toList());
        Map<UUID, Map<UUID, BinLot>> books = showBook ? books(farmId, ids) : Map.of();
        Map<UUID, BigDecimal> unitCosts = showBook
                ? inventory.lotUnitCosts(farmId, lines.values().stream().flatMap(List::stream)
                        .map(Line::lotId).filter(Objects::nonNull).distinct().toList())
                : Map.of();
        return counts.stream().map(c -> {
            UUID id = (UUID) c.get("id");
            return view(c, lines.getOrDefault(id, List.of()), books.getOrDefault(id, Map.of()), posted,
                    unitCosts, showBook);
        }).toList();
    }

    private StockCountDto view(Map<String, Object> count, List<Line> lines, Map<UUID, BinLot> binLots,
                               Map<UUID, BigDecimal[]> posted, Map<UUID, BigDecimal> unitCosts, boolean showBook) {
        Timestamp countedAt = (Timestamp) count.get("counted_at");
        String status = (String) count.get("status");

        List<StockCountLineDto> out = new ArrayList<>();
        Set<UUID> counted = new HashSet<>();
        for (Line line : lines) {
            List<String> flags = new ArrayList<>();
            BigDecimal atCount = null;
            BigDecimal now = null;
            BigDecimal correction = null;
            if (line.lotId() == null) {
                flags.add("UNKNOWN_LOT");
            } else {
                counted.add(line.lotId());
                if (showBook) {
                    BinLot binLot = binLots.get(line.lotId());
                    Book book = binLot == null ? Book.NONE : binLot.book();
                    BigDecimal[] done = posted.get(line.id());
                    atCount = done != null ? done[0] : book.atCount();
                    now = book.now();
                    correction = done != null ? done[1] : null;
                    if (status.equals("submitted") && book.moved()) {
                        flags.add(book.countedAgain() ? "COUNTED_AGAIN" : "MOVED_SINCE_COUNT");
                    }
                }
            }
            out.add(new StockCountLineDto(line.id(), line.itemId(), line.itemName(), line.uom(), line.lotId(),
                    line.lotCode(), line.counted(), atCount, now, correction,
                    showBook && line.lotId() != null ? unitCosts.get(line.lotId()) : null,
                    List.copyOf(flags)));
        }
        for (BinLot lot : binLots.values()) {
            if (!counted.contains(lot.lotId()) && lot.book().atCount().signum() > 0) {
                out.add(new StockCountLineDto(null, lot.itemId(), lot.itemName(), lot.uom(), lot.lotId(),
                        lot.lotCode(), null, lot.book().atCount(), null, null, null, List.of("NOT_COUNTED")));
            }
        }
        UUID recordedBy = (UUID) count.get("recorded_by");
        UUID decidedBy = (UUID) count.get("decided_by");
        return new StockCountDto((UUID) count.get("id"), (UUID) count.get("bin_id"), (String) count.get("bin_code"),
                countedAt.toInstant(), (String) count.get("notes"), status, recordedBy, decidedBy,
                (String) count.get("decision_note"), Objects.equals(recordedBy, decidedBy), out);
    }

    /** All lines post in one transaction, so a refused line leaves the count waiting. */
    @Transactional
    public StockCountDto post(UUID farmId, UUID orgId, UUID user, UUID id, PostCountRequest r) {
        Map<String, Object> count = lock(farmId, id);
        String status = (String) count.get("status");
        if (status.equals("posted")) return get(farmId, id, true);
        if (!status.equals("submitted")) throw conflict("INVALID_STATE_TRANSITION", "this count is " + status);
        UUID binId = (UUID) count.get("bin_id");
        Timestamp countedAt = (Timestamp) count.get("counted_at");

        List<Line> lines = lines(farmId, List.of(id)).getOrDefault(id, List.of()).stream().filter(l -> l.lotId() != null).toList();
        // Same order as a delivery confirmation, so the two cannot deadlock.
        lines.stream().map(Line::itemId).distinct().sorted(java.util.Comparator.comparing(UUID::toString)).forEach(item ->
                jdbc.queryForList("select id from inv_items where id = ? for update", item));
        Map<UUID, PostLineDecision> decisions = new HashMap<>();
        for (PostLineDecision d : r.lines()) decisions.put(d.lineId(), d);

        for (Line line : lines) {
            Book book = book(farmId, binId, line.lotId(), countedAt);
            PostLineDecision d = decisions.get(line.id());
            boolean differs = line.counted().compareTo(book.atCount()) != 0;
            if (!differs && !book.moved()) continue;
            if (d == null) throw new IllegalArgumentException("decide every line that differs");

            BigDecimal correction = BigDecimal.ZERO;
            UUID ledgerId = null;
            String reason = blankToNull(d.reason());
            if (!d.apply()) {
                if (reason == null) throw new IllegalArgumentException("a skipped line needs a reason");
            } else {
                if (book.countedAgain()) {
                    throw conflict("COUNTED_AGAIN", "stock was corrected after this count; count the shelf again");
                }
                if (book.moved() && d.movementTiming() == null) {
                    throw conflict("MOVEMENT_CHOICE_REQUIRED",
                            "say whether the later movement happened before or after the count");
                }
                correction = StockCountMath.correction(line.counted(), book.atCount(), book.now(),
                        book.moved() ? d.movementTiming() : null);
                if (correction.signum() != 0) {
                    ledgerId = inventory.adjust(farmId, orgId, user, new AdjustmentRequest(line.itemId(),
                            line.lotId(), binId, correction, reason == null ? "Stock count" : reason),
                            "stock_count", id);
                }
            }
            jdbc.update("insert into inv_stock_count_postings (organization_id, farm_id, line_id, applied, book_qty,"
                            + " correction_qty, movement_timing, reason, ledger_id) values (?,?,?,?,?,?,?,?,?)",
                    orgId, farmId, line.id(), d.apply(), book.atCount(), correction,
                    book.moved() ? d.movementTiming() : null, reason, ledgerId);
        }
        decide(farmId, id, user, "posted", r.note());
        return get(farmId, id, true);
    }

    @Transactional
    public StockCountDto reject(UUID farmId, UUID user, UUID id, String note) {
        if (blankToNull(note) == null) throw new IllegalArgumentException("a rejection needs a note");
        String status = (String) lock(farmId, id).get("status");
        if (status.equals("rejected")) return get(farmId, id, true);
        if (!status.equals("submitted")) throw conflict("INVALID_STATE_TRANSITION", "this count is " + status);
        decide(farmId, id, user, "rejected", note);
        return get(farmId, id, true);
    }

    private Map<String, Object> lock(UUID farmId, UUID id) {
        List<Map<String, Object>> found = jdbc.queryForList(
                "select status, bin_id, counted_at from inv_stock_counts where farm_id = ? and id = ? for update",
                farmId, id);
        if (found.isEmpty()) throw new AccessDeniedException("access denied");
        return found.get(0);
    }

    private void decide(UUID farmId, UUID id, UUID user, String status, String note) {
        jdbc.update("update inv_stock_counts set status = ?, decided_by = ?, decided_at = now(), decision_note = ?"
                + " where farm_id = ? and id = ?", status, user, blankToNull(note), farmId, id);
    }

    private void require(String countSql, Object... args) {
        Integer n = jdbc.queryForObject(countSql, Integer.class, args);
        if (n == null || n == 0) throw new AccessDeniedException("access denied");
    }

    private static ConflictException conflict(String code, String message) {
        return new ConflictException(code, message);
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
