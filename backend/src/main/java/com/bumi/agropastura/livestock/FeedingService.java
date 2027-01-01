package com.bumi.agropastura.livestock;

import com.bumi.agropastura.events.DomainEventPublisher;
import com.bumi.agropastura.inventory.InventoryService;
import com.bumi.agropastura.inventory.InventoryService.PartialIssue;
import com.bumi.agropastura.livestock.LivestockDtos.*;
import com.bumi.agropastura.service.ConflictException;
import com.bumi.agropastura.service.HerdEventService;
import com.bumi.agropastura.service.ModuleConfigService;
import com.bumi.agropastura.service.WorkOrderService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.*;

/**
 * Unified feeding entry point for web and mobile (D1, D2, D3).
 * Records the feeding event and its append-only stock status in one transaction,
 * drawing available FEFO stock up to the requested amount without ever failing on short stock.
 */
@Service
@RequiredArgsConstructor
public class FeedingService {

    private final JdbcTemplate jdbc;
    private final InventoryService inventory;
    private final ModuleConfigService modules;
    private final DomainEventPublisher events;

    public record FeedingCommand(
            UUID eventId,
            UUID groupId,
            UUID itemId,
            String itemText,
            BigDecimal quantity,
            String uom,
            OffsetDateTime observedAt,
            Integer head,
            String note
    ) {}

    private record ItemSpec(UUID id, String name, String uomCode, BigDecimal toBaseFactor) {}

    @Transactional
    public FeedingDto record(UUID farmId, UUID orgId, UUID user, FeedingCommand c) {
        if (c.quantity() == null || c.quantity().signum() <= 0) {
            throw new IllegalArgumentException("feeding quantity must be > 0");
        }
        // Lock herd row first so concurrent retries & head checks serialize cleanly
        List<UUID> locked = jdbc.queryForList(
                "select id from animal_groups where id = ? and farm_id = ? for update",
                UUID.class, c.groupId(), farmId);
        if (locked.isEmpty()) {
            throw new AccessDeniedException("access denied");
        }

        if (c.eventId() != null) {
            List<Map<String, Object>> existing = jdbc.queryForList(
                    "select group_id, event_type, recorded_by from livestock_events where id = ?",
                    c.eventId());
            if (!existing.isEmpty()) {
                Map<String, Object> row = existing.get(0);
                if (c.groupId().equals(row.get("group_id"))
                        && "feeding".equals(row.get("event_type"))
                        && user.equals(row.get("recorded_by"))) {
                    return existingStatus(c.eventId());
                }
                throw new ConflictException("event id already used");
            }
        }

        OffsetDateTime obs = c.observedAt() != null ? c.observedAt() : OffsetDateTime.now(zone(farmId));
        LocalDate feedingDay = obs.atZoneSameInstant(zone(farmId)).toLocalDate();
        if (feedingDay.isAfter(LocalDate.now(zone(farmId)))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "date cannot be in the future");
        }
        com.bumi.agropastura.service.HerdEventService.requireOpen(jdbc, c.groupId(), feedingDay, 0);
        Timestamp at = WorkOrderService.deviceTime(obs);
        Integer heads = c.head() != null ? c.head() : headCount(c.groupId());
        // an emptied flock can still get a late record; the ledger takes no head count of 0
        if (heads != null && heads == 0) heads = null;
        UUID eventId = c.eventId() != null ? c.eventId() : UUID.randomUUID();

        // D2: free-text phone feeding with no itemId -> unlinked
        if (c.itemId() == null) {
            if (c.itemText() == null || c.itemText().isBlank() || c.uom() == null || c.uom().isBlank()) {
                throw new IllegalArgumentException("feeding needs: item, quantity, uom");
            }
            jdbc.update("""
                    insert into livestock_events (id, farm_id, group_id, event_type, head, quantity, uom, item,
                                                  note, observed_at, recorded_by)
                    values (?, ?, ?, 'feeding', ?, ?, ?, ?, ?, ?, ?)
                    """, eventId, farmId, c.groupId(), heads, c.quantity(), c.uom().trim(),
                    c.itemText().trim(), c.note(), at, user);
            insertStockEntry(farmId, eventId, "unlinked", null, null, BigDecimal.ZERO, null, null, user);
            publishEvent(farmId, eventId, c.groupId());
            return new FeedingDto(eventId, "unlinked", null, BigDecimal.ZERO);
        }

        ItemSpec item = loadFeedItem(orgId, c.itemId());
        if (c.uom() != null && !c.uom().isBlank() && !item.uomCode().equals(c.uom().trim())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "uom must match item unit: " + item.uomCode());
        }
        BigDecimal requestedKg = c.quantity().multiply(item.toBaseFactor()).setScale(4, RoundingMode.HALF_UP);

        jdbc.update("""
                insert into livestock_events (id, farm_id, group_id, event_type, head, quantity, uom, item,
                                              item_id, note, observed_at, recorded_by)
                values (?, ?, ?, 'feeding', ?, ?, 'kg', ?, ?, ?, ?, ?)
                """, eventId, farmId, c.groupId(), heads, requestedKg, item.name(), item.id(), c.note(), at, user);

        // D3: inventory module off -> save as inventory_off
        if (!modules.isEnabled(orgId, "inventory")) {
            insertStockEntry(farmId, eventId, "inventory_off", item.id(), requestedKg, BigDecimal.ZERO,
                    null, null, user);
            publishEvent(farmId, eventId, c.groupId());
            return new FeedingDto(eventId, "inventory_off", requestedKg, BigDecimal.ZERO);
        }

        // a feeding entered late may only draw what the store could have given that day
        PartialIssue issued = inventory.issueAsOf(
                farmId, orgId, user, item.id(), c.quantity(), "herd", c.groupId(), feedingDay);
        BigDecimal issuedKg = issued.issued().multiply(item.toBaseFactor()).setScale(4, RoundingMode.HALF_UP);
        for (UUID ledgerId : issued.ledgerIds()) {
            jdbc.update("""
                    insert into lvs_feeding_ledger_links (farm_id, event_id, inv_ledger_id)
                    values (?, ?, ?)
                    """, farmId, eventId, ledgerId);
        }
        String status = issued.issued().compareTo(c.quantity()) >= 0 ? "posted" : "short";
        boolean heldPresent = "short".equals(status) && inventory.hasBlockedStockAsOf(farmId, item.id(), feedingDay);
        insertStockEntry(farmId, eventId, status, item.id(), requestedKg, issuedKg, null, null, heldPresent, user);
        publishEvent(farmId, eventId, c.groupId());
        return new FeedingDto(eventId, status, requestedKg, issuedKg, heldPresent);
    }

    public UnsettledFeedingsResponse unsettled(UUID farmId) {
        List<UnsettledFeedingDto> feedings = jdbc.query("""
                select c.event_id, e.group_id, g.code as group_code, g.name as group_name,
                       e.item as item_text, c.item_id, e.quantity, e.uom,
                       c.requested_kg, c.issued_kg, c.status, c.held_stock_present, e.observed_at
                  from current_lvs_feeding_stock c
                  join livestock_events e on e.id = c.event_id
                  join animal_groups g on g.id = e.group_id
                 where c.farm_id = ? and c.status in ('short', 'unlinked', 'inventory_off')
                 order by c.held_stock_present desc, e.observed_at desc, c.created_at desc
                """, (rs, i) -> new UnsettledFeedingDto(
                rs.getObject("event_id", UUID.class),
                rs.getObject("group_id", UUID.class),
                rs.getString("group_code"),
                rs.getString("group_name"),
                rs.getString("item_text"),
                rs.getObject("item_id", UUID.class),
                rs.getBigDecimal("quantity"),
                rs.getString("uom"),
                rs.getBigDecimal("requested_kg"),
                rs.getBigDecimal("issued_kg"),
                rs.getString("status"),
                rs.getBoolean("held_stock_present"),
                rs.getTimestamp("observed_at").toInstant().atOffset(zone(farmId).getRules().getOffset(java.time.Instant.now()))
        ), farmId);

        List<UnlinkedHerdIssueDto> unlinked = jdbc.query("""
                select l.id as ledger_id, l.item_id, i.code as item_code, i.name as item_name,
                       abs(l.quantity) as quantity, i.uom_code, l.reference_id as group_id,
                       g.code as group_code, l.created_at
                  from inv_ledger l
                  join inv_items i on i.id = l.item_id
                  join animal_groups g on g.id = l.reference_id and g.farm_id = l.farm_id
                 where l.farm_id = ?
                   and l.movement_type = 'issue'
                   and l.reference_type = 'herd'
                   and i.category = 'feed'
                   and not exists (select 1 from lvs_feeding_ledger_links lk where lk.inv_ledger_id = l.id)
                 order by l.created_at desc
                 limit 100
                """, (rs, i) -> new UnlinkedHerdIssueDto(
                rs.getObject("ledger_id", UUID.class),
                rs.getObject("item_id", UUID.class),
                rs.getString("item_code"),
                rs.getString("item_name"),
                rs.getBigDecimal("quantity"),
                rs.getString("uom_code"),
                rs.getObject("group_id", UUID.class),
                rs.getString("group_code"),
                rs.getTimestamp("created_at").toInstant().atOffset(java.time.ZoneOffset.UTC)
        ), farmId);

        return new UnsettledFeedingsResponse(feedings, unlinked);
    }

    @Transactional
    public FeedingDto settle(UUID farmId, UUID orgId, UUID user, UUID eventId, SettleRequest r) {
        List<Map<String, Object>> evs = jdbc.queryForList("""
                select e.id, e.group_id, e.observed_at,
                       c.status, c.item_id, c.requested_kg, c.issued_kg
                  from livestock_events e
                  join current_lvs_feeding_stock c on c.event_id = e.id
                 where e.farm_id = ? and e.id = ? and e.event_type = 'feeding'
                 for update of e
                """, farmId, eventId);
        if (evs.isEmpty()) {
            throw new AccessDeniedException("access denied");
        }
        Map<String, Object> ev = evs.get(0);
        String currentStatus = (String) ev.get("status");
        if ("posted".equals(currentStatus) || "settled".equals(currentStatus)) {
            throw new ConflictException("feeding is already " + currentStatus);
        }
        UUID groupId = (UUID) ev.get("group_id");
        UUID currentItemId = (UUID) ev.get("item_id");
        BigDecimal requestedKg = (BigDecimal) ev.get("requested_kg");
        BigDecimal currentIssuedKg = (BigDecimal) ev.get("issued_kg");

        String mode = r.mode() == null ? "" : r.mode().trim();
        return switch (mode) {
            case "draw" -> {
                UUID targetItemId = r.itemId() != null ? r.itemId() : currentItemId;
                if (targetItemId == null) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "itemId is required for draw");
                }
                if (!modules.isEnabled(orgId, "inventory")) {
                    throw new AccessDeniedException("module not enabled: inventory");
                }
                ItemSpec item = loadFeedItem(orgId, targetItemId);
                BigDecimal targetKg = requestedKg != null ? requestedKg : BigDecimal.ZERO;
                BigDecimal missingKg = targetKg.subtract(currentIssuedKg).max(BigDecimal.ZERO);
                if (missingKg.signum() <= 0) {
                    insertStockEntry(farmId, eventId, "settled", targetItemId, targetKg, currentIssuedKg,
                            "draw", r.reason(), user);
                    yield new FeedingDto(eventId, "settled", targetKg, currentIssuedKg);
                }
                BigDecimal wantedUnits = missingKg.divide(item.toBaseFactor(), 4, RoundingMode.HALF_UP);
                LocalDate feedingDay = ((Timestamp) ev.get("observed_at")).toInstant().atZone(zone(farmId)).toLocalDate();
                PartialIssue pi = inventory.issueAvailable(
                        farmId, orgId, user, targetItemId, wantedUnits, "herd", groupId, feedingDay);
                BigDecimal addKg = pi.issued().multiply(item.toBaseFactor()).setScale(4, RoundingMode.HALF_UP);
                for (UUID ledgerId : pi.ledgerIds()) {
                    jdbc.update("insert into lvs_feeding_ledger_links (farm_id, event_id, inv_ledger_id) values (?, ?, ?)",
                            farmId, eventId, ledgerId);
                }
                BigDecimal newIssuedKg = currentIssuedKg.add(addKg).setScale(4, RoundingMode.HALF_UP);
                boolean complete = newIssuedKg.compareTo(targetKg) >= 0;
                String nextStatus = complete ? "settled" : "short";
                boolean heldPresent = !complete && inventory.hasBlockedStock(farmId, targetItemId, feedingDay);
                insertStockEntry(farmId, eventId, nextStatus, targetItemId, targetKg, newIssuedKg,
                        complete ? "draw" : null, r.reason(), heldPresent, user);
                yield new FeedingDto(eventId, nextStatus, targetKg, newIssuedKg, heldPresent);
            }
            case "link_existing" -> {
                if (r.ledgerIds() == null || r.ledgerIds().isEmpty()) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "ledgerIds required for link_existing");
                }
                BigDecimal linkedKg = BigDecimal.ZERO;
                UUID linkedItemId = currentItemId;
                for (UUID ledgerId : r.ledgerIds().stream().distinct().toList()) {
                    List<Map<String, Object>> rows = jdbc.queryForList("""
                            select l.id, l.farm_id, l.item_id, l.movement_type, l.reference_type, l.reference_id,
                                   abs(l.quantity) as qty, u.to_base_factor
                              from inv_ledger l
                              join inv_items i on i.id = l.item_id
                              join uom_definitions u on u.code = i.uom_code
                             where l.id = ?
                            """, ledgerId);
                    if (rows.isEmpty() || !farmId.equals(rows.get(0).get("farm_id"))) {
                        throw new AccessDeniedException("access denied");
                    }
                    Map<String, Object> lrow = rows.get(0);
                    if (!"issue".equals(lrow.get("movement_type"))
                            || !"herd".equals(lrow.get("reference_type"))
                            || !groupId.equals(lrow.get("reference_id"))) {
                        throw new ConflictException("ledger line is not a herd issue for this group");
                    }
                    Integer used = jdbc.queryForObject(
                            "select count(*) from lvs_feeding_ledger_links where inv_ledger_id = ?",
                            Integer.class, ledgerId);
                    if (used != null && used > 0) {
                        throw new ConflictException("ledger line already linked to a feeding");
                    }
                    if (linkedItemId == null) linkedItemId = (UUID) lrow.get("item_id");
                    BigDecimal qty = (BigDecimal) lrow.get("qty");
                    BigDecimal factor = (BigDecimal) lrow.get("to_base_factor");
                    linkedKg = linkedKg.add(qty.multiply(factor));
                    jdbc.update("insert into lvs_feeding_ledger_links (farm_id, event_id, inv_ledger_id) values (?, ?, ?)",
                            farmId, eventId, ledgerId);
                }
                BigDecimal newIssuedKg = currentIssuedKg.add(linkedKg).setScale(4, RoundingMode.HALF_UP);
                insertStockEntry(farmId, eventId, "settled", linkedItemId, requestedKg, newIssuedKg,
                        "link_existing", r.reason(), user);
                yield new FeedingDto(eventId, "settled", requestedKg, newIssuedKg);
            }
            case "no_stock" -> {
                if (r.reason() == null || r.reason().isBlank()) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "reason is required for no_stock");
                }
                insertStockEntry(farmId, eventId, "settled", currentItemId, requestedKg, currentIssuedKg,
                        "no_stock", r.reason().trim(), user);
                yield new FeedingDto(eventId, "settled", requestedKg, currentIssuedKg);
            }
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "unknown settle mode: " + mode);
        };
    }

    private FeedingDto existingStatus(UUID eventId) {
        return jdbc.query("""
                select event_id, status, requested_kg, issued_kg, held_stock_present
                  from current_lvs_feeding_stock
                 where event_id = ?
                """, rs -> rs.next()
                ? new FeedingDto(rs.getObject("event_id", UUID.class), rs.getString("status"),
                        rs.getBigDecimal("requested_kg"), rs.getBigDecimal("issued_kg"),
                        rs.getBoolean("held_stock_present"))
                : new FeedingDto(eventId, "posted", null, BigDecimal.ZERO, false), eventId);
    }

    private void insertStockEntry(UUID farmId, UUID eventId, String status, UUID itemId,
                                  BigDecimal requestedKg, BigDecimal issuedKg,
                                  String settleMode, String reason, UUID user) {
        insertStockEntry(farmId, eventId, status, itemId, requestedKg, issuedKg, settleMode, reason, false, user);
    }

    private void insertStockEntry(UUID farmId, UUID eventId, String status, UUID itemId,
                                  BigDecimal requestedKg, BigDecimal issuedKg,
                                  String settleMode, String reason, boolean heldStockPresent, UUID user) {
        jdbc.update("""
                insert into lvs_feeding_stock_entries (
                    farm_id, event_id, status, item_id, requested_kg, issued_kg, settle_mode, reason,
                    held_stock_present, recorded_by
                ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, farmId, eventId, status, itemId, requestedKg, issuedKg, settleMode, reason, heldStockPresent, user);
    }

    private ItemSpec loadFeedItem(UUID orgId, UUID itemId) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                select i.id, i.organization_id, i.name, i.uom_code, u.dimension, u.to_base_factor
                  from inv_items i
                  join uom_definitions u on u.code = i.uom_code
                 where i.id = ?
                """, itemId);
        if (rows.isEmpty() || !orgId.equals(rows.get(0).get("organization_id"))) {
            throw new AccessDeniedException("access denied");
        }
        Map<String, Object> r = rows.get(0);
        if (!"mass".equals(r.get("dimension"))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "feed items must use a mass unit");
        }
        return new ItemSpec((UUID) r.get("id"), (String) r.get("name"),
                (String) r.get("uom_code"), (BigDecimal) r.get("to_base_factor"));
    }

    private int headCount(UUID groupId) {
        Integer n = jdbc.queryForObject("select " + HerdEventService.HEAD_COUNT + " from animal_groups g where g.id = ?",
                Integer.class, groupId);
        return n == null ? 0 : n;
    }

    private ZoneId zone(UUID farmId) {
        return ZoneId.of(jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId));
    }

    private void publishEvent(UUID farmId, UUID eventId, UUID groupId) {
        events.publish(farmId, DomainEventPublisher.LIVESTOCK_EVENT_RECORDED, "livestock_event", eventId,
                Map.of("groupId", groupId, "type", "feeding"));
    }
}
