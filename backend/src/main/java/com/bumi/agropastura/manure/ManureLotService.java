package com.bumi.agropastura.manure;

import com.bumi.agropastura.manure.ManureDtos.CollectRequest;
import com.bumi.agropastura.manure.ManureDtos.LotDto;
import com.bumi.agropastura.service.ConflictException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/**
 * Manure lots. One collection, of a pen or of a digester, is one lot and one trace lot; stock is the sum of an
 * append-only movement ledger, so it is never stored and a lot can never go below zero.
 */
@Service
@RequiredArgsConstructor
public class ManureLotService {

    /**
     * Whether manure of pen {@code l.pen_id} collected on {@code l.collected_on} must be held: a quarantine pen,
     * or a herd now in that pen with a hold covering that farm day. A late hold on a herd that has already
     * left the pen is not seen.
     */
    private static final String PEN_HELD = "(exists (select 1 from livestock_pens p"
            + " where p.id = l.pen_id and p.is_quarantine)"
            + " or exists (select 1 from animal_groups g join quarantine_holds q on q.group_id = g.id"
            + "   where g.pen_id = l.pen_id and livestock_day(l.farm_id, q.starts_at) <= l.collected_on"
            + "   and (q.released_at is null or livestock_day(l.farm_id, q.released_at) >= l.collected_on)))";

    private static final String LOTS = "select l.*, t.lot_code,"
            + " l.released_at is null and (l.held_at_collection or " + PEN_HELD + ") as held,"
            + " (select sum(m.quantity) from manure_movements m where m.lot_id = l.id) as on_hand"
            + " from manure_lots l join trace_lots t on t.id = l.trace_lot_id where l.farm_id = ?";

    private final JdbcTemplate jdbc;
    private final Clock clock;

    /** Today where the farm is, not where the server is. */
    public LocalDate farmToday(UUID farmId) {
        String zone = jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId);
        return LocalDate.ofInstant(clock.instant(), ZoneId.of(zone));
    }

    @Transactional
    public UUID collect(UUID farmId, UUID orgId, UUID user, CollectRequest r) {
        String penCode = jdbc.queryForList("select code from livestock_pens where id = ? and farm_id = ?",
                        String.class, r.penId(), farmId)
                .stream().findFirst()
                .orElseThrow(() -> new AccessDeniedException("access denied"));
        create(farmId, orgId, user, new NewLot(r.id(), r.penId(), null, "M-" + penCode, r.collectedOn(), r.form(),
                        r.quantity(), r.basis(), r.nPct(), r.pPct(), r.kPct(), r.note()),
                () -> jdbc.queryForObject("select " + PEN_HELD
                                + " from (select ?::uuid as farm_id, ?::uuid as pen_id, ?::date as collected_on) l",
                        Boolean.class, farmId, r.penId(), r.collectedOn()));
        return r.id();
    }

    /** A lot to be made: from a pen ({@code penId}) or out of a digester ({@code digesterId}). */
    record NewLot(UUID id, UUID penId, UUID digesterId, String codeStem, LocalDate collectedOn, String form,
                  BigDecimal quantity, String basis, BigDecimal nPct, BigDecimal pPct, BigDecimal kPct, String note) {
    }

    /**
     * Makes the trace lot, the lot and its {@code collected} movement. Returns {@code false} and writes nothing when
     * this same record was saved before. {@code heldIfNew} runs only for a new record, so a caller can also refuse
     * it there without refusing a repeat.
     */
    boolean create(UUID farmId, UUID orgId, UUID user, NewLot r, BooleanSupplier heldIfNew) {
        BigDecimal quantity = amount(r.quantity());
        BigDecimal n = percent(r.nPct());
        BigDecimal p = percent(r.pPct());
        BigDecimal k = percent(r.kPct());

        // a phone may send the same record twice at once: the second waits here, then finds the first
        jdbc.query("select pg_advisory_xact_lock(hashtextextended(?, 0))", rs -> {
        }, r.id().toString());
        List<Boolean> same = jdbc.queryForList("select farm_id = ? and pen_id is not distinct from ?::uuid"
                        + " and digester_id is not distinct from ?::uuid"
                        + " and collected_on = ? and form = ? and quantity = ? and basis = ?"
                        + " and n_pct is not distinct from ?::numeric and p_pct is not distinct from ?::numeric"
                        + " and k_pct is not distinct from ?::numeric and note is not distinct from ?::text"
                        + " and recorded_by = ? from manure_lots where id = ?",
                Boolean.class, farmId, r.penId(), r.digesterId(), r.collectedOn(), r.form(), quantity, r.basis(),
                n, p, k, r.note(), user, r.id());
        if (!same.isEmpty()) {
            if (same.get(0)) return false;
            throw new ConflictException("record id already used");
        }
        if (r.collectedOn().isAfter(farmToday(farmId))) {
            throw new IllegalArgumentException("collectedOn is after today");
        }

        boolean held = heldIfNew.getAsBoolean();
        String uom = r.form().equals("solid") ? "kg" : "L";
        UUID traceLot = UUID.randomUUID();
        String lotCode = r.codeStem() + "-" + r.collectedOn().format(DateTimeFormatter.BASIC_ISO_DATE)
                + "-" + r.id().toString().substring(0, 8);
        jdbc.update("insert into trace_lots (id, organization_id, farm_id, lot_code, lot_kind, origin_domain,"
                        + " origin_entity_id, quantity, uom_code, status, created_by)"
                        + " values (?,?,?,?,'livestock_output','livestock',?,?,?,?,?)",
                traceLot, orgId, farmId, lotCode, r.id(), quantity, uom, held ? "quarantined" : "active", user);
        jdbc.update("insert into manure_lots (id, farm_id, kind, pen_id, digester_id, collected_on, form, uom_code,"
                        + " quantity, basis, n_pct, p_pct, k_pct, held_at_collection, trace_lot_id, note, recorded_by)"
                        + " values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                r.id(), farmId, r.digesterId() == null ? "manure" : "digestate", r.penId(), r.digesterId(),
                r.collectedOn(), r.form(), uom, quantity, r.basis(), n, p, k, held, traceLot, r.note(), user);
        move(UUID.randomUUID(), farmId, r.id(), "collected", quantity, r.collectedOn(), null, null, user);
        return true;
    }

    /** Newest collection first. Available means not voided and something left; held lots are included. */
    public List<LotDto> lots(UUID farmId, boolean onlyAvailable) {
        String sql = onlyAvailable ? "select * from (" + LOTS + ") x where voided_at is null and on_hand > 0"
                : LOTS;
        return jdbc.query(sql + " order by collected_on desc, created_at desc",
                (rs, i) -> new LotDto(rs.getObject("id", UUID.class), rs.getObject("trace_lot_id", UUID.class),
                        rs.getString("lot_code"), rs.getString("kind"), rs.getObject("pen_id", UUID.class),
                        rs.getObject("digester_id", UUID.class), rs.getObject("collected_on", LocalDate.class),
                        rs.getString("form"), rs.getString("uom_code"), rs.getBigDecimal("quantity"),
                        rs.getBigDecimal("on_hand"), rs.getString("basis"), rs.getBigDecimal("n_pct"),
                        rs.getBigDecimal("p_pct"), rs.getBigDecimal("k_pct"), rs.getBoolean("held"),
                        rs.getTimestamp("voided_at") != null, rs.getString("note"),
                        "bumi://v1/manure_lot/" + rs.getString("id")),
                farmId);
    }

    /**
     * Takes {@code quantity} from a lot and returns what is left. The lot row lock serializes users of one lot.
     * A repeat of the same movement returns what is left now and takes nothing.
     */
    @Transactional
    public BigDecimal draw(UUID farmId, UUID lotId, UUID movementId, String kind, BigDecimal quantity,
                           UUID referenceId, LocalDate on, String reason, UUID user) {
        Lot lot = lock(farmId, lotId);
        BigDecimal take = amount(quantity);
        List<Boolean> same = jdbc.queryForList("select lot_id = ? and kind = ? and quantity = ? and moved_on = ?"
                        + " and reference_id is not distinct from ?::uuid from manure_movements where id = ?",
                Boolean.class, lotId, kind, take.negate(), on, referenceId, movementId);
        if (!same.isEmpty()) {
            if (same.get(0)) return onHand(lotId);
            throw new ConflictException("record id already used");
        }
        if (lot.voided()) throw new ConflictException("lot is voided");
        if (lot.held() && !kind.equals("discarded")) throw new ConflictException("lot is held for quarantine");
        if (on.isBefore(lot.collectedOn()) || on.isAfter(farmToday(farmId))) {
            throw new IllegalArgumentException("date must be between the collection date and today");
        }
        BigDecimal left = onHand(lotId).subtract(take);
        if (left.signum() < 0) throw new ConflictException("not enough left in this lot");
        move(movementId, farmId, lotId, kind, take.negate(), on, referenceId, reason, user);
        if (left.signum() == 0) {
            jdbc.update("update trace_lots set status = 'consumed' where id = ?", lot.traceLotId());
        }
        return left;
    }

    @Transactional
    public void release(UUID farmId, UUID lotId, String reason, UUID user) {
        Lot lot = lock(farmId, lotId);
        if (lot.voided() || !lot.held()) throw new ConflictException("lot is not held");
        jdbc.update("update manure_lots set released_at = ?, released_by = ?, release_reason = ? where id = ?",
                Timestamp.from(clock.instant()), user, reason.trim(), lotId);
        jdbc.update("update trace_lots set status = 'active' where id = ? and status = 'quarantined'",
                lot.traceLotId());
    }

    /** Only a lot nothing has been taken from. */
    @Transactional
    public void voidLot(UUID farmId, UUID lotId, String reason, UUID user) {
        Lot lot = lock(farmId, lotId);
        if (jdbc.queryForObject("select count(*) from manure_movements where lot_id = ? and kind <> 'collected'",
                Integer.class, lotId) > 0) {
            throw new ConflictException("lot has already been used or voided");
        }
        move(UUID.randomUUID(), farmId, lotId, "voided", onHand(lotId).negate(), farmToday(farmId), null,
                reason.trim(), user);
        jdbc.update("update manure_lots set voided_at = ?, voided_by = ?, void_reason = ? where id = ?",
                Timestamp.from(clock.instant()), user, reason.trim(), lotId);
        jdbc.update("update trace_lots set status = 'voided' where id = ?", lot.traceLotId());
    }

    private record Lot(UUID traceLotId, LocalDate collectedOn, boolean held, boolean voided) {
    }

    /** Locks first and reads second, so the read sees what the previous holder committed. */
    private Lot lock(UUID farmId, UUID lotId) {
        if (jdbc.queryForList("select 1 from manure_lots where id = ? and farm_id = ? for update",
                lotId, farmId).isEmpty()) {
            throw new AccessDeniedException("access denied");
        }
        return jdbc.queryForObject(LOTS + " and l.id = ?",
                (rs, i) -> new Lot(rs.getObject("trace_lot_id", UUID.class),
                        rs.getObject("collected_on", LocalDate.class), rs.getBoolean("held"),
                        rs.getTimestamp("voided_at") != null),
                farmId, lotId);
    }

    private BigDecimal onHand(UUID lotId) {
        return jdbc.queryForObject("select sum(quantity) from manure_movements where lot_id = ?",
                BigDecimal.class, lotId);
    }

    private void move(UUID id, UUID farmId, UUID lotId, String kind, BigDecimal quantity, LocalDate on,
                      UUID referenceId, String reason, UUID user) {
        jdbc.update("insert into manure_movements (id, farm_id, lot_id, kind, quantity, moved_on, reference_id,"
                        + " reason, recorded_by) values (?,?,?,?,?,?,?,?,?)",
                id, farmId, lotId, kind, quantity, on, referenceId, reason, user);
    }

    private static BigDecimal amount(BigDecimal quantity) {
        BigDecimal q = quantity.setScale(4, RoundingMode.HALF_UP);
        if (q.signum() <= 0) throw new IllegalArgumentException("quantity must be above zero");
        return q;
    }

    private static BigDecimal percent(BigDecimal pct) {
        return pct == null ? null : pct.setScale(4, RoundingMode.HALF_UP);
    }
}
