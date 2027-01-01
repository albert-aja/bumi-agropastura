package com.bumi.agropastura.aquaculture;

import com.bumi.agropastura.aquaculture.AquacultureDtos.AquaLedgerLineDto;
import com.bumi.agropastura.aquaculture.AquacultureDtos.AquaSettleResultDto;
import com.bumi.agropastura.aquaculture.AquacultureDtos.AquaUnsettledFeedingDto;
import com.bumi.agropastura.aquaculture.AquacultureDtos.AquaUnsettledFeedingsResponse;
import com.bumi.agropastura.inventory.InventoryService;
import com.bumi.agropastura.inventory.InventoryService.PartialIssue;
import com.bumi.agropastura.livestock.LivestockDtos.SettleRequest;
import com.bumi.agropastura.service.ConflictException;
import com.bumi.agropastura.service.ModuleConfigService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Stock-linked aquaculture feedings (Task 4). Short stock never refuses a feeding.
 * Corrections draw or return nothing by themselves; supervisors settle them via link_existing
 * against the prior event's ledger lines (without double-linking or double-drawing).
 */
@Service
@RequiredArgsConstructor
public class AquaFeedingService {

    private final JdbcTemplate jdbc;
    private final InventoryService inventory;
    private final ModuleConfigService modules;

    public void validateFeedItem(UUID orgId, UUID itemId) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                select organization_id, category, uom_code
                  from inv_items
                 where id = ?
                """, itemId);
        if (rows.isEmpty() || !orgId.equals(rows.get(0).get("organization_id"))) {
            throw new AccessDeniedException("access denied");
        }
        Map<String, Object> row = rows.get(0);
        if (!"feed".equals(row.get("category"))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "item must have category feed");
        }
        if (!"kg".equals(row.get("uom_code"))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "aquaculture feed item must use unit kg");
        }
    }

    @Transactional
    public void recordFeedingStock(UUID farmId, UUID orgId, UUID cohortId, UUID eventId,
                                   UUID itemId, BigDecimal weightKg, LocalDate feedingDay,
                                   UUID correctsEventId, UUID user) {
        BigDecimal requested = weightKg.setScale(4, RoundingMode.HALF_UP);
        // Review Focus #4: correcting a feeding draws or returns nothing by itself.
        if (correctsEventId != null) {
            insertStockEntry(farmId, eventId, "unlinked", itemId, requested, BigDecimal.ZERO,
                    null, null, false, user);
            return;
        }
        if (itemId == null) {
            insertStockEntry(farmId, eventId, "unlinked", null, requested, BigDecimal.ZERO,
                    null, null, false, user);
            return;
        }
        if (!modules.isEnabled(orgId, "inventory")) {
            insertStockEntry(farmId, eventId, "inventory_off", itemId, requested, BigDecimal.ZERO,
                    null, null, false, user);
            return;
        }
        // a feeding entered late may only draw what the store could have given that day
        PartialIssue issued = inventory.issueAsOf(
                farmId, orgId, user, itemId, requested, "aqua_cohort", cohortId, feedingDay);
        BigDecimal issuedKg = issued.issued().setScale(4, RoundingMode.HALF_UP);
        for (UUID ledgerId : issued.ledgerIds()) {
            jdbc.update("""
                    insert into aqua_feeding_ledger_links (farm_id, event_id, inv_ledger_id)
                    values (?, ?, ?)
                    """, farmId, eventId, ledgerId);
        }
        String status = issuedKg.compareTo(requested) >= 0 ? "posted" : "short";
        boolean heldPresent = "short".equals(status) && inventory.hasBlockedStockAsOf(farmId, itemId, feedingDay);
        insertStockEntry(farmId, eventId, status, itemId, requested, issuedKg, null, null, heldPresent, user);
    }

    public AquaUnsettledFeedingsResponse unsettled(UUID farmId) {
        List<AquaUnsettledFeedingDto> feedings = jdbc.query("""
                select s.event_id, e.cohort_id, c.code as cohort_code, e.weight_kg,
                       s.requested_kg, s.issued_kg, s.status, s.held_stock_present,
                       e.corrects_event_id, s.item_id, e.event_at
                  from current_aqua_feeding_stock s
                  join aqua_cohort_events e on e.id = s.event_id
                  join aqua_cohorts c on c.id = e.cohort_id
                 where s.farm_id = ?
                   and s.status in ('short', 'unlinked', 'inventory_off')
                   and not exists (
                       select 1 from aqua_cohort_events n where n.corrects_event_id = e.id
                   )
                 order by s.held_stock_present desc, e.event_at desc, s.created_at desc
                """, (rs, i) -> {
            UUID correctsId = rs.getObject("corrects_event_id", UUID.class);
            List<AquaLedgerLineDto> prior = correctsId == null ? List.of() : ancestorLedgerLines(farmId, correctsId);
            return new AquaUnsettledFeedingDto(
                    rs.getObject("event_id", UUID.class),
                    rs.getObject("cohort_id", UUID.class),
                    rs.getString("cohort_code"),
                    rs.getBigDecimal("weight_kg"),
                    rs.getBigDecimal("requested_kg"),
                    rs.getBigDecimal("issued_kg"),
                    rs.getString("status"),
                    rs.getBoolean("held_stock_present"),
                    correctsId,
                    rs.getObject("item_id", UUID.class),
                    rs.getTimestamp("event_at").toInstant().atOffset(ZoneOffset.UTC),
                    prior
            );
        }, farmId);

        List<AquaLedgerLineDto> unlinked = jdbc.query("""
                select l.id as ledger_id, l.item_id, i.code as item_code, i.name as item_name,
                       abs(l.quantity) as quantity, i.uom_code, l.reference_id as cohort_id,
                       c.code as cohort_code, null::uuid as linked_event_id, l.created_at
                  from inv_ledger l
                  join inv_items i on i.id = l.item_id
                  join aqua_cohorts c on c.id = l.reference_id and c.farm_id = l.farm_id
                 where l.farm_id = ?
                   and l.movement_type = 'issue'
                   and l.reference_type = 'aqua_cohort'
                   and i.category = 'feed'
                   and not exists (select 1 from aqua_feeding_ledger_links lk where lk.inv_ledger_id = l.id)
                 order by l.created_at desc
                 limit 100
                """, (rs, i) -> ledgerLine(rs), farmId);

        return new AquaUnsettledFeedingsResponse(feedings, unlinked);
    }

    @Transactional
    public AquaSettleResultDto settle(UUID farmId, UUID orgId, UUID user, UUID eventId, SettleRequest r) {
        List<Map<String, Object>> evs = jdbc.queryForList("""
                select e.id, e.cohort_id, e.event_at, e.corrects_event_id, f.timezone,
                       s.status, s.item_id, s.requested_kg, s.issued_kg,
                       exists (select 1 from aqua_cohort_events n where n.corrects_event_id = e.id) as superseded
                  from aqua_cohort_events e
                  join farms f on f.id = e.farm_id
                  join current_aqua_feeding_stock s on s.event_id = e.id
                 where e.farm_id = ? and e.id = ? and e.event_type = 'feeding'
                 for update of e
                """, farmId, eventId);
        if (evs.isEmpty()) {
            throw new AccessDeniedException("access denied");
        }
        Map<String, Object> ev = evs.get(0);
        if (Boolean.TRUE.equals(ev.get("superseded"))) {
            throw new ConflictException("cannot settle a superseded feeding event");
        }
        String currentStatus = (String) ev.get("status");
        if ("posted".equals(currentStatus) || "settled".equals(currentStatus)) {
            throw new ConflictException("feeding is already " + currentStatus);
        }
        UUID cohortId = (UUID) ev.get("cohort_id");
        UUID correctsId = (UUID) ev.get("corrects_event_id");
        UUID currentItemId = (UUID) ev.get("item_id");
        BigDecimal requestedKg = (BigDecimal) ev.get("requested_kg");
        BigDecimal currentIssuedKg = (BigDecimal) ev.get("issued_kg");
        ZoneId zone = ZoneId.of((String) ev.get("timezone"));
        LocalDate feedingDay = ((Timestamp) ev.get("event_at")).toInstant().atZone(zone).toLocalDate();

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
                validateFeedItem(orgId, targetItemId);
                BigDecimal targetKg = requestedKg != null ? requestedKg : BigDecimal.ZERO;
                BigDecimal missingKg = targetKg.subtract(currentIssuedKg).max(BigDecimal.ZERO);
                if (missingKg.signum() <= 0) {
                    insertStockEntry(farmId, eventId, "settled", targetItemId, targetKg, currentIssuedKg,
                            "draw", r.reason(), false, user);
                    yield new AquaSettleResultDto(eventId, "settled", targetKg, currentIssuedKg, false);
                }
                PartialIssue pi = inventory.issueAvailable(
                        farmId, orgId, user, targetItemId, missingKg, "aqua_cohort", cohortId, feedingDay);
                BigDecimal addKg = pi.issued().setScale(4, RoundingMode.HALF_UP);
                for (UUID ledgerId : pi.ledgerIds()) {
                    jdbc.update("""
                            insert into aqua_feeding_ledger_links (farm_id, event_id, inv_ledger_id)
                            values (?, ?, ?)
                            """, farmId, eventId, ledgerId);
                }
                BigDecimal newIssuedKg = currentIssuedKg.add(addKg).setScale(4, RoundingMode.HALF_UP);
                boolean complete = newIssuedKg.compareTo(targetKg) >= 0;
                String nextStatus = complete ? "settled" : "short";
                boolean heldPresent = !complete && inventory.hasBlockedStock(farmId, targetItemId, feedingDay);
                insertStockEntry(farmId, eventId, nextStatus, targetItemId, targetKg, newIssuedKg,
                        complete ? "draw" : null, r.reason(), heldPresent, user);
                yield new AquaSettleResultDto(eventId, nextStatus, targetKg, newIssuedKg, heldPresent);
            }
            case "link_existing" -> {
                if (r.ledgerIds() == null || r.ledgerIds().isEmpty()) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "ledgerIds required for link_existing");
                }
                Set<UUID> allowedAncestors = correctsId == null ? Set.of() : ancestorEventIds(correctsId);
                BigDecimal linkedKg = BigDecimal.ZERO;
                UUID linkedItemId = currentItemId;
                for (UUID ledgerId : r.ledgerIds().stream().distinct().toList()) {
                    List<Map<String, Object>> rows = jdbc.queryForList("""
                            select l.id, l.farm_id, l.item_id, l.movement_type, l.reference_type, l.reference_id,
                                   abs(l.quantity) as qty, i.category, u.to_base_factor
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
                            || !"aqua_cohort".equals(lrow.get("reference_type"))
                            || !cohortId.equals(lrow.get("reference_id"))
                            || !"feed".equals(lrow.get("category"))) {
                        throw new ConflictException("ledger line is not a feed issue for this cohort");
                    }
                    List<UUID> existingLinks = jdbc.queryForList(
                            "select event_id from aqua_feeding_ledger_links where inv_ledger_id = ?",
                            UUID.class, ledgerId);
                    if (!existingLinks.isEmpty()) {
                        UUID linkedTo = existingLinks.get(0);
                        if (!allowedAncestors.contains(linkedTo)) {
                            throw new ConflictException("ledger line already linked to another feeding");
                        }
                        // Already linked to the superseded event this correction replaces; do not duplicate link row.
                    } else {
                        jdbc.update("""
                                insert into aqua_feeding_ledger_links (farm_id, event_id, inv_ledger_id)
                                values (?, ?, ?)
                                """, farmId, eventId, ledgerId);
                    }
                    if (linkedItemId == null) linkedItemId = (UUID) lrow.get("item_id");
                    BigDecimal qty = (BigDecimal) lrow.get("qty");
                    BigDecimal factor = (BigDecimal) lrow.get("to_base_factor");
                    linkedKg = linkedKg.add(qty.multiply(factor));
                }
                BigDecimal newIssuedKg = currentIssuedKg.add(linkedKg).setScale(4, RoundingMode.HALF_UP);
                insertStockEntry(farmId, eventId, "settled", linkedItemId, requestedKg, newIssuedKg,
                        "link_existing", r.reason(), false, user);
                yield new AquaSettleResultDto(eventId, "settled", requestedKg, newIssuedKg, false);
            }
            case "no_stock" -> {
                if (r.reason() == null || r.reason().isBlank()) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "reason is required for no_stock");
                }
                insertStockEntry(farmId, eventId, "settled", currentItemId, requestedKg, currentIssuedKg,
                        "no_stock", r.reason().trim(), false, user);
                yield new AquaSettleResultDto(eventId, "settled", requestedKg, currentIssuedKg, false);
            }
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "unknown settle mode: " + mode);
        };
    }

    private Set<UUID> ancestorEventIds(UUID startEventId) {
        Set<UUID> ids = new HashSet<>();
        UUID cur = startEventId;
        while (cur != null && ids.add(cur)) {
            List<UUID> next = jdbc.queryForList(
                    "select corrects_event_id from aqua_cohort_events where id = ?", UUID.class, cur);
            cur = next.isEmpty() ? null : next.get(0);
        }
        return ids;
    }

    private List<AquaLedgerLineDto> ancestorLedgerLines(UUID farmId, UUID correctsEventId) {
        Set<UUID> ancestors = ancestorEventIds(correctsEventId);
        if (ancestors.isEmpty()) return List.of();
        List<AquaLedgerLineDto> out = new ArrayList<>();
        for (UUID ancId : ancestors) {
            out.addAll(jdbc.query("""
                    select l.id as ledger_id, l.item_id, i.code as item_code, i.name as item_name,
                           abs(l.quantity) as quantity, i.uom_code, l.reference_id as cohort_id,
                           c.code as cohort_code, lk.event_id as linked_event_id, l.created_at
                      from aqua_feeding_ledger_links lk
                      join inv_ledger l on l.id = lk.inv_ledger_id
                      join inv_items i on i.id = l.item_id
                      join aqua_cohorts c on c.id = l.reference_id
                     where lk.farm_id = ? and lk.event_id = ?
                     order by l.created_at asc
                    """, (rs, i) -> ledgerLine(rs), farmId, ancId));
        }
        return out;
    }

    private static AquaLedgerLineDto ledgerLine(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new AquaLedgerLineDto(
                rs.getObject("ledger_id", UUID.class),
                rs.getObject("item_id", UUID.class),
                rs.getString("item_code"),
                rs.getString("item_name"),
                rs.getBigDecimal("quantity"),
                rs.getString("uom_code"),
                rs.getObject("cohort_id", UUID.class),
                rs.getString("cohort_code"),
                rs.getObject("linked_event_id", UUID.class),
                rs.getTimestamp("created_at").toInstant().atOffset(ZoneOffset.UTC)
        );
    }

    private void insertStockEntry(UUID farmId, UUID eventId, String status, UUID itemId,
                                  BigDecimal requestedKg, BigDecimal issuedKg,
                                  String settleMode, String reason, boolean heldStockPresent, UUID user) {
        jdbc.update("""
                insert into aqua_feeding_stock_entries (
                    farm_id, event_id, status, item_id, requested_kg, issued_kg, settle_mode, reason,
                    held_stock_present, recorded_by
                ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, farmId, eventId, status, itemId, requestedKg, issuedKg, settleMode, reason,
                heldStockPresent, user);
    }
}

