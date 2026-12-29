package com.bumi.agropastura.livestock;

import com.bumi.agropastura.service.ConflictException;
import com.bumi.agropastura.inventory.InventoryDtos.ReceiptRequest;
import com.bumi.agropastura.inventory.InventoryService;
import com.bumi.agropastura.livestock.FeedDtos.FeedMillInputDto;
import com.bumi.agropastura.livestock.FeedDtos.FeedMillInputLine;
import com.bumi.agropastura.livestock.FeedDtos.FeedMillMixRequest;
import com.bumi.agropastura.livestock.FeedDtos.FeedMillRunDto;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Feed-mill mixing: draws the named feed lots and mints one traceable feed lot, recorded as a post-production
 * processing run. All in one transaction; nothing here operates a mixer.
 */
@Service
@RequiredArgsConstructor
public class FeedMillService {

    private record Item(UUID id, String code, BigDecimal toKg) {}

    private record Ingredient(Item item, UUID lotId, String lotCode, BigDecimal kg, UUID specId,
                              FeedBlend.Part part) {}

    private final JdbcTemplate jdbc;
    private final InventoryService inventory;

    @Transactional
    public FeedMillRunDto mix(UUID farmId, UUID orgId, UUID user, FeedMillMixRequest r) {
        LocalDate today = LocalDate.now(ZoneId.of(
                jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId)));
        if (r.mixedOn().isAfter(today)) throw new IllegalArgumentException("mixedOn cannot be in the future");
        if (r.expiresOn().isBefore(r.mixedOn())) throw new IllegalArgumentException("expiresOn is before mixedOn");
        Item output = feedItem(orgId, r.outputItemId());

        Set<UUID> lots = new HashSet<>();
        List<Ingredient> ingredients = new ArrayList<>();
        for (FeedMillInputLine line : r.inputs()) {
            if (!lots.add(line.lotId())) throw new IllegalArgumentException("each lot can be listed once");
            ingredients.add(ingredient(farmId, orgId, line, r.mixedOn(), today));
        }
        // items are locked in one order, so two mixes cannot deadlock
        ingredients.sort(Comparator.comparing((Ingredient i) -> i.item().id()).thenComparing(Ingredient::lotId));

        UUID runId = UUID.randomUUID();
        UUID mixId = UUID.randomUUID();
        BigDecimal totalKg = BigDecimal.ZERO;
        BigDecimal totalCost = BigDecimal.ZERO;
        boolean unpriced = false;
        for (Ingredient i : ingredients) {
            BigDecimal quantity = i.kg().divide(i.item().toKg(), 4, RoundingMode.HALF_UP);
            BigDecimal cost = inventory.issueLot(farmId, orgId, user, i.item().id(), i.lotId(), quantity, mixId,
                    "feed-mill mix", today);
            if (cost == null) unpriced = true;
            else totalCost = totalCost.add(cost);
            totalKg = totalKg.add(i.kg());
        }
        BigDecimal costPerKg = unpriced ? null : totalCost.divide(totalKg, 2, RoundingMode.HALF_UP);
        FeedBlend.Blend blend = FeedBlend.of(ingredients.stream().map(Ingredient::part).toList());

        String runCode = "MIX-" + r.mixedOn().format(DateTimeFormatter.BASIC_ISO_DATE) + "-"
                + runId.toString().substring(0, 8).toUpperCase(Locale.ROOT);
        String notes = r.notes() == null || r.notes().isBlank() ? null : r.notes().trim();
        jdbc.update("""
                insert into pp_processing_runs (id, farm_id, run_code, process_type, processed_on, total_input_kg,
                    total_output_kg, loss_kg, notes, recorded_by)
                values (?, ?, ?, 'other', ?, ?, ?, 0, ?, ?)
                """, runId, farmId, runCode, r.mixedOn(), totalKg, totalKg, notes, user);

        UUID traceLot = jdbc.queryForObject("""
                insert into trace_lots (organization_id, farm_id, lot_code, lot_kind, origin_domain, origin_entity_id,
                    product_code, quantity, uom_code, weight_kg, container_type, harvested_on, status, created_by)
                values (?, ?, ?, 'bulk_processed', 'post_production', ?, ?, ?, 'kg', ?, 'loose', ?, 'active', ?)
                returning id
                """, UUID.class, orgId, farmId, runCode, runId, output.code(), totalKg, totalKg, r.mixedOn(), user);
        // quarantine or recall of an ingredient's source then blocks the mixed lot too
        for (Ingredient i : ingredients) {
            jdbc.update("""
                    insert into trace_lot_edges (organization_id, farm_id, parent_lot_id, child_lot_id, relation_type,
                        source_domain, source_event_id)
                    select ?, ?, t.trace_lot_id, ?, 'processed_into', 'post_production', ?
                      from inv_lot_trace_links t
                     where t.inv_lot_id = ? and t.farm_id = ?
                       and not exists (select 1 from trace_lot_edges e
                                        where e.parent_lot_id = t.trace_lot_id and e.child_lot_id = ?)
                    """, orgId, farmId, traceLot, runId, i.lotId(), farmId, traceLot);
        }
        jdbc.update("""
                insert into pp_processing_outputs (farm_id, processing_run_id, output_lot_id, product_code,
                    container_type, quantity_kg)
                values (?, ?, ?, ?, 'loose', ?)
                """, farmId, runId, traceLot, output.code(), totalKg);

        BigDecimal unitCost = costPerKg == null ? null
                : costPerKg.multiply(output.toKg()).setScale(2, RoundingMode.HALF_UP);
        UUID outputLot = inventory.receiveWithLedger(farmId, orgId, user, new ReceiptRequest(output.id(),
                r.outputBinId(), runCode, r.expiresOn(), totalKg.divide(output.toKg(), 4, RoundingMode.HALF_UP),
                unitCost)).lotId();
        inventory.linkTraceLot(farmId, outputLot, traceLot);

        UUID specId = null;
        if (r.recordSpec() && blend.dryMatterPct() != null) {
            // an existing spec of that date stays: specs are never overwritten
            specId = jdbc.query("""
                    insert into feed_nutrient_specs (farm_id, inv_item_id, effective_from, dry_matter_pct,
                        crude_protein_pct, metabolizable_energy_mj_kg, tdn_pct, source, notes, created_by)
                    values (?, ?, ?, ?, ?, ?, ?, 'manual', ?, ?)
                    on conflict (farm_id, inv_item_id, effective_from) do nothing
                    returning id
                    """, rs -> rs.next() ? rs.getObject("id", UUID.class) : null, farmId, output.id(), r.mixedOn(),
                    blend.dryMatterPct(), blend.crudeProteinPct(), blend.meMjKg(), blend.tdnPct(),
                    "Blended by feed-mill run " + runCode, user);
        }

        jdbc.update("""
                insert into feed_mill_mix_runs (id, farm_id, processing_run_id, output_item_id, output_lot_id,
                    output_trace_lot_id, mixed_on, total_kg, dry_matter_pct, crude_protein_pct,
                    metabolizable_energy_mj_kg, unit_cost_idr_per_kg, expires_on, nutrient_spec_id, created_by)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, mixId, farmId, runId, output.id(), outputLot, traceLot, r.mixedOn(), totalKg,
                blend.dryMatterPct(), blend.crudeProteinPct(), blend.meMjKg(), costPerKg, r.expiresOn(), specId, user);
        for (Ingredient i : ingredients) {
            jdbc.update("""
                    insert into feed_mill_mix_inputs (farm_id, mix_run_id, item_id, lot_id, quantity_kg, spec_id)
                    values (?, ?, ?, ?, ?, ?)
                    """, farmId, mixId, i.item().id(), i.lotId(), i.kg(), i.specId());
        }
        return runs(farmId, mixId).get(0);
    }

    public List<FeedMillRunDto> runs(UUID farmId) {
        return runs(farmId, null);
    }

    private List<FeedMillRunDto> runs(UUID farmId, UUID onlyId) {
        return jdbc.query("""
                select m.*, p.run_code, i.code as item_code, l.lot_code
                  from feed_mill_mix_runs m
                  join pp_processing_runs p on p.id = m.processing_run_id
                  join inv_items i on i.id = m.output_item_id
                  join inv_lots l on l.id = m.output_lot_id
                 where m.farm_id = ? and (?::uuid is null or m.id = ?::uuid)
                 order by m.mixed_on desc, m.created_at desc
                 limit 100
                """, (rs, n) -> {
            UUID id = rs.getObject("id", UUID.class);
            return new FeedMillRunDto(id, rs.getString("run_code"), rs.getObject("mixed_on", LocalDate.class),
                    rs.getObject("output_item_id", UUID.class), rs.getString("item_code"),
                    rs.getObject("output_lot_id", UUID.class), rs.getString("lot_code"),
                    rs.getBigDecimal("total_kg"), rs.getBigDecimal("dry_matter_pct"),
                    rs.getBigDecimal("crude_protein_pct"), rs.getBigDecimal("metabolizable_energy_mj_kg"),
                    rs.getBigDecimal("unit_cost_idr_per_kg"), rs.getObject("expires_on", LocalDate.class),
                    rs.getObject("nutrient_spec_id", UUID.class) != null, inputs(farmId, id));
        }, farmId, onlyId, onlyId);
    }

    private List<FeedMillInputDto> inputs(UUID farmId, UUID mixId) {
        return jdbc.query("""
                select x.item_id, i.code, x.lot_id, l.lot_code, x.quantity_kg
                  from feed_mill_mix_inputs x
                  join inv_items i on i.id = x.item_id
                  join inv_lots l on l.id = x.lot_id
                 where x.farm_id = ? and x.mix_run_id = ? order by i.code, l.lot_code
                """, (rs, n) -> new FeedMillInputDto(rs.getObject("item_id", UUID.class), rs.getString("code"),
                rs.getObject("lot_id", UUID.class), rs.getString("lot_code"), rs.getBigDecimal("quantity_kg")),
                farmId, mixId);
    }

    private Item feedItem(UUID orgId, UUID itemId) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                select i.code, i.category, u.dimension, u.to_base_factor
                  from inv_items i join uom_definitions u on u.code = i.uom_code
                 where i.id = ? and i.organization_id = ?""", itemId, orgId);
        if (rows.isEmpty()) throw new AccessDeniedException("access denied");
        Map<String, Object> row = rows.get(0);
        if (!"feed".equals(row.get("category")) || !"mass".equals(row.get("dimension"))) {
            throw new IllegalArgumentException("item " + row.get("code") + " must be a feed item in a mass unit");
        }
        return new Item(itemId, (String) row.get("code"), (BigDecimal) row.get("to_base_factor"));
    }

    private Ingredient ingredient(UUID farmId, UUID orgId, FeedMillInputLine line, LocalDate mixedOn, LocalDate today) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                select item_id, lot_code, expires_on, inv_lot_block_reason(id) as block_reason
                  from inv_lots where id = ? and farm_id = ?""", line.lotId(), farmId);
        if (rows.isEmpty()) throw new AccessDeniedException("access denied");
        Map<String, Object> row = rows.get(0);
        String lotCode = (String) row.get("lot_code");
        if (row.get("block_reason") != null) throw new ConflictException("lot " + lotCode + " is on hold");
        java.sql.Date expires = (java.sql.Date) row.get("expires_on");
        if (expires != null && expires.toLocalDate().isBefore(today)) {
            throw new ConflictException("lot " + lotCode + " has expired");
        }
        Item item = feedItem(orgId, (UUID) row.get("item_id"));
        List<Map<String, Object>> specs = jdbc.queryForList("""
                select id, dry_matter_pct, crude_protein_pct, metabolizable_energy_mj_kg, tdn_pct
                  from feed_nutrient_specs
                 where farm_id = ? and inv_item_id = ? and effective_from <= ?
                 order by effective_from desc limit 1""", farmId, item.id(), mixedOn);
        Map<String, Object> s = specs.isEmpty() ? Map.of() : specs.get(0);
        return new Ingredient(item, line.lotId(), lotCode, line.quantityKg(), (UUID) s.get("id"),
                new FeedBlend.Part(line.quantityKg(), (BigDecimal) s.get("dry_matter_pct"),
                        (BigDecimal) s.get("crude_protein_pct"), (BigDecimal) s.get("metabolizable_energy_mj_kg"),
                        (BigDecimal) s.get("tdn_pct")));
    }
}
