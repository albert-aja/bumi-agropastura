package com.bumi.agropastura.service;

import java.util.Map;
import com.bumi.agropastura.commerce.partnership.PartnershipService;
import com.bumi.agropastura.events.DomainEventPublisher;
import com.bumi.agropastura.dto.CoreOpsDtos.*;
import com.bumi.agropastura.livestock.FeedingService;
import com.bumi.agropastura.loss.LossDtos.LossType;
import com.bumi.agropastura.loss.LossReviewService;
import com.bumi.agropastura.mapper.FarmMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

/**
 * Herds and flocks. Head count is derived from an append-only event ledger. Quarantine and
 * withdrawal periods are enforced here, at the time the event happened on the device.
 */
@Service
@RequiredArgsConstructor
public class HerdEventService {

    /** Opening head plus every ledger event; the SQL function (017) is the only definition of the sign. */
    public static final String HEAD_COUNT = "g.initial_head + coalesce((select sum(livestock_head_delta(e))"
            + " from livestock_events e where e.group_id = g.id), 0)";

    private final JdbcTemplate jdbc;
    private final DomainEventPublisher events;
    private final WithdrawalAuditService audit;
    private final FaunaRecalcService fauna;
    private final com.bumi.agropastura.lots.ProductionLotService lots;
    private final java.time.Clock clock;
    private final FeedingService feeding;
    private final FarmMapper farms;
    private final LossReviewService losses;
    private final com.bumi.agropastura.cropprotection.ResistanceRotationService rotation;

    public List<PenDto> pens(UUID farmId) {
        return jdbc.query("select * from livestock_pens where farm_id = ? order by code",
                (rs, i) -> new PenDto(rs.getObject("id", UUID.class), rs.getString("code"), rs.getString("name"),
                        rs.getBoolean("is_quarantine"), (Integer) rs.getObject("capacity"), rs.getBigDecimal("area_m2")),
                farmId);
    }

    @Transactional
    public UUID createPen(UUID farmId, PenRequest r) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into livestock_pens (id, farm_id, code, name, is_quarantine, capacity, area_m2)"
                + " values (?,?,?,?,?,?,?)", id, farmId, r.code(), r.name(), r.quarantine(), r.capacity(), r.areaM2());
        if (r.areaM2() != null) fauna.penChanged(farmId, id, true);
        return id;
    }

    @Transactional
    public void setPenArea(UUID farmId, UUID penId, java.math.BigDecimal areaM2) {
        requirePen(farmId, penId);
        jdbc.update("update livestock_pens set area_m2 = ? where id = ?", areaM2, penId);
        fauna.penChanged(farmId, penId, true);
    }

    @Transactional
    public UUID createGroup(UUID farmId, GroupRequest r) {
        if ("fish".equals(r.species())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "fish herds belong in the aquaculture module");
        }
        if ("pig".equalsIgnoreCase(r.species())) {
            Map<String, Object> flags = jdbc.queryForMap(
                    "select halal_designated, allow_porcine from farms where id = ?", farmId);
            boolean halal = Boolean.TRUE.equals(flags.get("halal_designated"));
            boolean allowPorcine = Boolean.TRUE.equals(flags.get("allow_porcine"));
            if (halal) {
                throw new ConflictException("HALAL_ESTATE_PORCINE_FORBIDDEN: porcine herds are not allowed on Halal-designated farms");
            }
            if (!allowPorcine) {
                throw new ConflictException("PORCINE_NOT_ALLOWED_ON_FARM: farm has not opted into porcine livestock");
            }
        }
        requirePen(farmId, r.penId());
        String ownershipMode = PartnershipService.normalizeOwnershipMode(r.ownershipMode());
        PartnershipService.validateAssetOwnership(jdbc, farmId, ownershipMode, r.partnerId());
        UUID id = UUID.randomUUID();
        jdbc.update("insert into animal_groups (id, farm_id, code, name, species, pen_id, initial_head,"
                        + " ownership_mode, partner_id, placed_on, hatch_set_on, created_at)"
                        + " values (?,?,?,?,?,?,?,?,?,?,?,?)", id, farmId, r.code(), r.name(), r.species(), r.penId(),
                r.initialHead(), ownershipMode, r.partnerId(),
                r.placedOn() == null ? null : java.sql.Date.valueOf(r.placedOn()),
                r.hatchSetOn() == null ? null : java.sql.Date.valueOf(r.hatchSetOn()),
                Timestamp.from(clock.instant())); // the day it joined, on the same clock the pen runs use
        fauna.penChanged(farmId, r.penId(), false);
        return id;
    }

    /** Sets or clears when a herd was placed and how old it was then. */
    @Transactional
    public GroupDto setPlacement(UUID farmId, UUID groupId, GroupPlacementRequest r) {
        requireGroup(farmId, groupId);
        if (r.placedOn() != null && r.placedOn().isAfter(today(farmId))) {
            throw new IllegalArgumentException("placedOn is in the future");
        }
        jdbc.update("update animal_groups set placed_on = ?, placed_age_days = ? where id = ?",
                r.placedOn() == null ? null : java.sql.Date.valueOf(r.placedOn()),
                r.placedOn() == null || r.placedAgeDays() == null ? 0 : r.placedAgeDays(), groupId);
        return groups(farmId).stream().filter(g -> g.id().equals(groupId)).findFirst().orElseThrow();
    }

    private java.time.LocalDate today(UUID farmId) {
        String zone = jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId);
        return java.time.LocalDate.now(clock.withZone(java.time.ZoneId.of(zone)));
    }

    public List<GroupDto> groups(UUID farmId) {
        java.time.LocalDate today = today(farmId);
        return jdbc.query("select g.*, cp.name as partner_name, " + HEAD_COUNT + " as head_count,"
                        + " exists (select 1 from quarantine_holds q where q.group_id = g.id"
                        + "   and q.released_at is null) as quarantined,"
                        + " (select max(e.observed_at + make_interval(days => e.withdrawal_days))"
                        + "   from livestock_events e where e.group_id = g.id and e.withdrawal_days > 0"
                        + "   and e.observed_at + make_interval(days => e.withdrawal_days) > now()) as withdrawal_until"
                        + " from animal_groups g"
                        + " left join com_counterparties cp on cp.id = g.partner_id and cp.farm_id = g.farm_id"
                        + " where g.farm_id = ? order by g.code",
                (rs, i) -> {
                    Timestamp until = rs.getTimestamp("withdrawal_until");
                    java.sql.Date placedSql = rs.getDate("placed_on");
                    java.sql.Date hatchSql = rs.getDate("hatch_set_on");
                    java.time.LocalDate placedOn = placedSql == null ? null : placedSql.toLocalDate();
                    Integer ageDays = placedOn == null ? null : Math.toIntExact(rs.getInt("placed_age_days")
                            + java.time.temporal.ChronoUnit.DAYS.between(placedOn, today));
                    return new GroupDto(rs.getObject("id", UUID.class), rs.getString("code"), rs.getString("name"),
                            rs.getString("species"), rs.getObject("pen_id", UUID.class), rs.getLong("head_count"),
                            rs.getBoolean("quarantined"),
                            until == null ? null : until.toInstant().atOffset(ZoneOffset.UTC),
                            rs.getString("ownership_mode"), rs.getObject("partner_id", UUID.class),
                            rs.getString("partner_name"), placedOn,
                            hatchSql == null ? null : hatchSql.toLocalDate(), ageDays,
                            placedOn == null ? null : rs.getInt("placed_age_days"),
                            rs.getObject("closed_on", java.time.LocalDate.class));
                }, farmId);
    }

    @Transactional
    public void updateGroupDates(UUID farmId, UUID groupId, GroupDatesRequest r) {
        requireGroup(farmId, groupId);
        // without a placement date there is no placement age either
        jdbc.update("update animal_groups set placed_on = ?, hatch_set_on = ?,"
                        + " placed_age_days = case when ? then 0 else placed_age_days end where id = ? and farm_id = ?",
                r.placedOn() == null ? null : java.sql.Date.valueOf(r.placedOn()),
                r.hatchSetOn() == null ? null : java.sql.Date.valueOf(r.hatchSetOn()),
                r.placedOn() == null, groupId, farmId);
    }

    /** The newest 500 events of one herd, oldest first. */
    public List<LivestockEventDto> events(UUID farmId, UUID groupId) {
        requireGroup(farmId, groupId);
        // a rejected death and the adjustment that reverses it both say so
        return jdbc.query("select e.*, (select coalesce(d.decision, 'pending') from loss_reviews r"
                        + " left join loss_decisions d on d.review_id = r.id"
                        + " where r.farm_id = e.farm_id and r.loss_type = 'cattle_death'"
                        + " and (r.record_id = e.id or d.reversal_id = e.id) limit 1) as loss_status"
                        + " from (select * from livestock_events where group_id = ?"
                        + " order by observed_at desc, created_at desc limit 500) e order by observed_at, created_at",
                (rs, i) -> new LivestockEventDto(rs.getObject("id", UUID.class), rs.getString("event_type"),
                        (Integer) rs.getObject("head"), rs.getBigDecimal("quantity"), rs.getString("uom"),
                        rs.getString("item"), rs.getString("product"), rs.getObject("from_pen_id", UUID.class),
                        rs.getObject("to_pen_id", UUID.class), (Integer) rs.getObject("withdrawal_days"),
                        rs.getString("note"), time(rs.getTimestamp("observed_at")),
                        rs.getObject("recorded_by", UUID.class), rs.getObject("animal_id", UUID.class),
                        rs.getObject("inv_lot_id", UUID.class), rs.getObject("inv_ledger_id", UUID.class),
                        rs.getString("loss_status")),
                groupId);
    }

    /** Quarantine holds of one herd, newest first. */
    public List<QuarantineHoldDto> holds(UUID farmId, UUID groupId) {
        requireGroup(farmId, groupId);
        return jdbc.query("select * from quarantine_holds where group_id = ? order by starts_at desc",
                (rs, i) -> new QuarantineHoldDto(rs.getObject("id", UUID.class), rs.getString("reason"),
                        time(rs.getTimestamp("starts_at")), time(rs.getTimestamp("released_at")),
                        rs.getObject("created_by", UUID.class), rs.getObject("released_by", UUID.class)),
                groupId);
    }

    private static OffsetDateTime time(Timestamp t) {
        return t == null ? null : t.toInstant().atOffset(ZoneOffset.UTC);
    }

    private void requireGroup(UUID farmId, UUID groupId) {
        if (jdbc.queryForList("select 1 from animal_groups where id = ? and farm_id = ?", groupId, farmId).isEmpty()) {
            throw new AccessDeniedException("access denied");
        }
    }

    @Transactional
    public UUID record(UUID farmId, UUID groupId, LivestockEventRequest r, UUID user) {
        if ("feeding".equals(r.type())) {
            validate(r);
            if ("bee".equals(species(farmId, groupId))) {
                throw new ConflictException("BEE_COLONY_NOT_FED: bee colonies do not use a ration, feeding is not recorded");
            }
            var farm = farms.selectById(farmId);
            if (farm == null) throw new AccessDeniedException("access denied");
            return feeding.record(farmId, farm.getOrganizationId(), user, new FeedingService.FeedingCommand(
                    r.id(), groupId, r.itemId(), r.item(), r.quantity(), r.uom(),
                    r.observedAt(), r.head(), r.note())).id();
        }
        UUID pen = lockGroup(farmId, groupId);
        // checked after the lock, so a concurrent retry of the same event is seen here
        List<Boolean> existing = jdbc.queryForList(
                "select group_id = ? and event_type = ? and recorded_by = ? from livestock_events where id = ?",
                Boolean.class, groupId, r.type(), user, r.id());
        if (!existing.isEmpty()) {
            if (existing.get(0)) return r.id();
            throw new ConflictException("event id already used");
        }
        Timestamp at = WorkOrderService.deviceTime(r.observedAt());
        validate(r);

        if (r.type().equals("output") && "live_animal".equals(r.product())) {
            throw new ConflictException(
                    "Sales are recorded as a trip by a supervisor on the web. / Penjualan dicatat sebagai perjalanan oleh supervisor di web.");
        }
        if (r.type().equals("output")) {
            requireNotQuarantined(groupId, at, at);
            requireNoWithdrawal(groupId, at, at);
        }
        boolean removal = r.type().equals("mortality") || "live_animal".equals(r.product());
        int headDelta = r.head() == null ? 0 : removal ? -r.head() : r.type().equals("birth") ? r.head() : 0;
        requireOpen(jdbc, groupId, losses.farmDay(farmId, at), headDelta);
        if (r.animalId() != null) {
            requireActiveAnimal(groupId, r.animalId());
            if (!removal) requireStarted(r.animalId(), losses.farmDay(farmId, at));
        }
        if (removal) {
            requireCanRemove(groupId, r.head(), at, r.animalId() == null ? 0 : 1);
        }
        UUID toPen = null;
        if (r.type().equals("movement")) {
            boolean toQuarantine = requirePen(farmId, r.toPenId());
            if (!toQuarantine) requireNotQuarantined(groupId, at, at);
            toPen = r.toPenId();
        }
        if (r.invLotId() != null && jdbc.queryForObject(
                "select count(*) from inv_lots where id = ? and farm_id = ?", Integer.class, r.invLotId(), farmId) == 0) {
            throw new AccessDeniedException("access denied");
        }
        if (r.invLedgerId() != null && jdbc.queryForObject(
                "select count(*) from inv_ledger where id = ? and farm_id = ? and movement_type = 'issue'",
                Integer.class, r.invLedgerId(), farmId) == 0) {
            throw new AccessDeniedException("access denied");
        }
        if (r.itemId() != null && jdbc.queryForObject(
                "select count(*) from inv_items i join farms f on f.organization_id = i.organization_id"
                        + " where i.id = ? and f.id = ?",
                Integer.class, r.itemId(), farmId) == 0) {
            throw new AccessDeniedException("access denied");
        }
        jdbc.update("insert into livestock_events (id, farm_id, group_id, event_type, head, quantity, uom, item,"
                        + " product, from_pen_id, to_pen_id, withdrawal_days, note, observed_at, recorded_by,"
                        + " animal_id, item_id, inv_lot_id, inv_ledger_id)"
                        + " values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                r.id(), farmId, groupId, r.type(), r.head(), r.quantity(), r.uom(), r.item(), r.product(),
                toPen == null ? null : pen, toPen, r.withdrawalDays(), r.note(), at, user, r.animalId(),
                r.itemId(), r.invLotId(), r.invLedgerId());
        events.publish(farmId, DomainEventPublisher.LIVESTOCK_EVENT_RECORDED, "livestock_event", r.id(),
                Map.of("groupId", groupId, "type", r.type()));
        if ("treatment".equals(r.type())) {
            var farm = farms.selectById(farmId);
            java.time.ZoneId tz = (farm != null && farm.getTimezone() != null && !farm.getTimezone().isBlank())
                    ? java.time.ZoneId.of(farm.getTimezone())
                    : java.time.ZoneId.of("Asia/Jakarta");
            rotation.evaluateAndAlertForHerdTreatment(farmId, groupId, java.time.LocalDate.ofInstant(at.toInstant(), tz));
        }
        if (r.withdrawalDays() != null && r.withdrawalDays() > 0) audit.onTreatment(farmId, r.id());
        else if (r.type().equals("output")) {
            lots.onLivestockOutput(farmId, r.id(), groupId, r.product(), r.quantity(), r.head(), r.uom(), at, user);
            audit.onLedgerEvent(farmId, at);
        }
        if (removal && r.animalId() != null) {
            jdbc.update("update lvs_animals set status = ? where id = ?",
                    r.type().equals("mortality") ? "dead" : "sold", r.animalId());
        }
        if (toPen != null) jdbc.update("update animal_groups set pen_id = ? where id = ?", toPen, groupId);
        if (r.type().equals("mortality")) {
            losses.onRecorded(farmId, LossType.CATTLE_DEATH, r.id(), groupId, losses.farmDay(farmId, at),
                    BigDecimal.valueOf(r.head()), null, user);
        }
        return r.id();
    }

    /**
     * Writes one vaccination to the ledger, with the same event and audit as {@link #record}. Call with the group
     * locked, inside the caller's transaction. {@code reference} is the first event when this one only holds
     * another herd for the same shot; it is not audited, since the first event's audit follows moved animals.
     */
    public void insertVaccination(UUID farmId, UUID groupId, UUID id, String vaccine, Integer withdrawalDays,
                                  String note, Timestamp at, UUID user, UUID reference) {
        requireOpen(jdbc, groupId, losses.farmDay(farmId, at), 0);
        jdbc.update("insert into livestock_events (id, farm_id, group_id, event_type, item, withdrawal_days, note,"
                        + " observed_at, recorded_by, reference_id) values (?,?,?,'vaccination',?,?,?,?,?,?)",
                id, farmId, groupId, vaccine, withdrawalDays, note, at, user, reference);
        events.publish(farmId, DomainEventPublisher.LIVESTOCK_EVENT_RECORDED, "livestock_event", id,
                Map.of("groupId", groupId, "type", "vaccination"));
        if (reference == null && withdrawalDays != null && withdrawalDays > 0) audit.onTreatment(farmId, id);
    }

    public String species(UUID farmId, UUID groupId) {
        return jdbc.queryForList("select species from animal_groups where id = ? and farm_id = ?",
                        String.class, groupId, farmId)
                .stream().findFirst()
                .orElseThrow(() -> new AccessDeniedException("access denied"));
    }

    @Transactional
    public void quarantine(UUID farmId, UUID groupId, QuarantineRequest r, UUID user) {
        lockGroup(farmId, groupId);
        jdbc.update("insert into quarantine_holds (farm_id, group_id, reason, starts_at, created_by)"
                        + " values (?,?,?,?,?) on conflict (group_id) where released_at is null do nothing",
                farmId, groupId, r.reason().trim(), WorkOrderService.deviceTime(r.at()), user);
    }

    @Transactional
    public void release(UUID farmId, UUID groupId, ReleaseRequest r, UUID user) {
        lockGroup(farmId, groupId);
        jdbc.update("update quarantine_holds set released_at = ?, released_by = ?"
                + " where group_id = ? and released_at is null", WorkOrderService.deviceTime(r.at()), user, groupId);
    }

    /**
     * Call after writing a head change, inside the same transaction and with the group locked.
     * The count may not be negative on any day, nor below the number of registered active animals.
     */
    public void checkBalance(UUID groupId) {
        Long lowest = jdbc.queryForObject("select g.initial_head + least(0, coalesce((select min(running) from"
                + " (select sum(sum(livestock_head_delta(e))) over (order by livestock_day(e.farm_id, e.observed_at)) as running"
                + " from livestock_events e where e.group_id = g.id group by livestock_day(e.farm_id, e.observed_at)) t), 0))"
                + " from animal_groups g where g.id = ?", Long.class, groupId);
        if (lowest < 0) throw new ConflictException("head count would become negative");
        Long registered = jdbc.queryForObject(
                "select count(*) from lvs_animals where group_id = ? and status = 'active'", Long.class, groupId);
        if (headCount(groupId) < registered) {
            throw new ConflictException("head count would drop below the registered animals; name the animal");
        }
    }

    /** Checked before writing: {@code head} must be there on that day and on every later day. */
    private void requireCanRemove(UUID groupId, int head, Timestamp at, int namedAnimals) {
        Long lowest = jdbc.queryForObject("select min(balance) from (select g.initial_head + coalesce(sum("
                        + "livestock_head_delta(e)) filter (where livestock_day(e.farm_id, e.observed_at) <= d.day), 0) as balance"
                        + " from (select livestock_day((select farm_id from animal_groups where id = ?), ?) as day union select livestock_day(farm_id, observed_at)"
                        + " from livestock_events where group_id = ? and observed_at > ?) d"
                        + " cross join animal_groups g left join livestock_events e on e.group_id = g.id"
                        + " where g.id = ? group by d.day, g.initial_head) t",
                Long.class, groupId, at, groupId, at, groupId);
        if (head > lowest) throw new ConflictException("only " + lowest + " head in this group");
        Long registered = jdbc.queryForObject(
                "select count(*) from lvs_animals where group_id = ? and status = 'active'", Long.class, groupId);
        if (headCount(groupId) - head < registered - namedAnimals) {
            throw new ConflictException("head count would drop below the registered animals; name the animal");
        }
    }

    /** A hive gives nothing before it exists. A hive without a start date is not checked. */
    private void requireStarted(UUID animalId, java.time.LocalDate day) {
        java.time.LocalDate start = jdbc.queryForObject("select birth_date from lvs_animals where id = ?",
                java.time.LocalDate.class, animalId);
        if (start != null && day.isBefore(start)) throw new ConflictException("the colony started on " + start);
    }

    private void requireActiveAnimal(UUID groupId, UUID animalId) {
        List<String> status = jdbc.queryForList("select status from lvs_animals where id = ? and group_id = ?",
                String.class, animalId, groupId);
        if (status.isEmpty()) throw new ConflictException("animal is not in this group");
        if (!status.get(0).equals("active")) throw new ConflictException("animal is already " + status.get(0));
    }

    public int headCount(UUID groupId) {
        return jdbc.queryForObject("select " + HEAD_COUNT + " from animal_groups g where g.id = ?",
                Integer.class, groupId);
    }

    static void validate(LivestockEventRequest r) {
        String missing = switch (r.type()) {
            case "feeding" -> r.quantity() == null || r.uom() == null || (r.item() == null && r.itemId() == null)
                    ? "item, quantity, uom" : null;
            case "weighing" -> r.quantity() == null ? "quantity" : null;
            case "health" -> r.note() == null || r.note().isBlank() ? "note" : null;
            case "treatment" -> r.item() == null || r.withdrawalDays() == null ? "item, withdrawalDays" : null;
            case "vaccination" -> r.item() == null ? "item" : null;
            case "birth", "mortality" -> r.head() == null ? "head" : null;
            case "movement" -> r.toPenId() == null ? "toPenId" : null;
            case "output" -> r.product() == null ? "product"
                    : r.product().equals("live_animal") ? (r.head() == null ? "head" : null)
                    : (r.quantity() == null || r.uom() == null ? "quantity, uom" : null);
            default -> "type";
        };
        if (missing != null) throw new IllegalArgumentException(r.type() + " needs: " + missing);
        // honey and beeswax are taken from one hive, which stays where it is
        boolean hiveHarvest = r.type().equals("output") && ("honey".equals(r.product()) || "beeswax".equals(r.product()));
        if (r.animalId() != null && !hiveHarvest
                && !((r.type().equals("mortality") || "live_animal".equals(r.product()))
                && r.head() != null && r.head() == 1)) {
            throw new IllegalArgumentException(
                    "animalId is one head of a death or a live animal sale, or the hive of a honey or beeswax harvest");
        }
        if (!r.type().equals("output") && r.product() != null) {
            throw new IllegalArgumentException("product is only valid for output");
        }
    }

    /**
     * A closed flock takes no record dated after its last day. An earlier one, synced late, is kept only when it
     * leaves the head count alone. Call with the group locked.
     */
    public static void requireOpen(JdbcTemplate jdbc, UUID groupId, java.time.LocalDate day, int headDelta) {
        java.time.LocalDate closedOn = jdbc.queryForObject("select closed_on from animal_groups where id = ?",
                java.time.LocalDate.class, groupId);
        if (closedOn == null) return;
        if (day.isAfter(closedOn)) {
            throw new ConflictException("the flock was closed on " + closedOn);
        }
        if (headDelta != 0) {
            throw new ConflictException("the flock is closed; a late record cannot change its head count");
        }
    }

    /** Returns the group's current pen; the row lock serializes events of one group. */
    public UUID lockGroup(UUID farmId, UUID groupId) {
        return jdbc.query("select pen_id from animal_groups where id = ? and farm_id = ? for update",
                        (rs, i) -> rs.getObject("pen_id", UUID.class), groupId, farmId)
                .stream().findFirst()
                .orElseThrow(() -> new AccessDeniedException("access denied"));
    }

    /** Returns whether the pen is a quarantine pen. */
    private boolean requirePen(UUID farmId, UUID penId) {
        return jdbc.queryForList("select is_quarantine from livestock_pens where id = ? and farm_id = ?",
                        Boolean.class, penId, farmId)
                .stream().findFirst()
                .orElseThrow(() -> new AccessDeniedException("access denied"));
    }

    /** Refused when a hold overlaps {@code from}..{@code to}; pass the same instant twice for one moment. */
    public void requireNotQuarantined(UUID groupId, Timestamp from, Timestamp to) {
        List<String> reason = jdbc.queryForList("select reason from quarantine_holds where group_id = ?"
                        + " and starts_at <= ? and (released_at is null or released_at > ?)",
                String.class, groupId, to, from);
        if (!reason.isEmpty()) throw new ConflictException("group is under quarantine: " + reason.get(0));
    }

    public void requireNoWithdrawal(UUID groupId, Timestamp from, Timestamp to) {
        List<String> item = jdbc.queryForList("select item from livestock_events where group_id = ?"
                        + " and withdrawal_days > 0 and observed_at <= ?"
                        + " and observed_at + make_interval(days => withdrawal_days) > ?",
                String.class, groupId, to, from);
        if (!item.isEmpty()) throw new ConflictException("withdrawal period after treatment: " + item.get(0));
    }
}
