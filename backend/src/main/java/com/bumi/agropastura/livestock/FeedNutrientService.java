package com.bumi.agropastura.livestock;

import com.bumi.agropastura.service.ConflictException;
import com.bumi.agropastura.livestock.FeedDtos.FeedNutrientSpecDto;
import com.bumi.agropastura.livestock.FeedDtos.FeedNutrientSpecRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** Append-only, effective-dated nutrient figures of feed items. A correction is a row with a later date. */
@Service
@RequiredArgsConstructor
public class FeedNutrientService {

    private static final String SELECT = """
            select s.id, s.inv_item_id, i.code, i.name, s.effective_from, s.dry_matter_pct, s.moisture_pct,
                   s.crude_protein_pct, s.metabolizable_energy_mj_kg, s.tdn_pct, s.source, s.notes, s.created_at
              from feed_nutrient_specs s join inv_items i on i.id = s.inv_item_id
            """;

    private final JdbcTemplate jdbc;

    /** The newest spec of each feed item on the farm. */
    public List<FeedNutrientSpecDto> latest(UUID farmId) {
        return jdbc.query("select * from (" + SELECT.replaceFirst("select ", "select distinct on (s.inv_item_id) ")
                        + " where s.farm_id = ? order by s.inv_item_id, s.effective_from desc) t order by t.code",
                FeedNutrientService::row, farmId);
    }

    public FeedNutrientSpecDto add(UUID farmId, UUID orgId, UUID user, FeedNutrientSpecRequest r) {
        List<String> category = jdbc.queryForList(
                "select category from inv_items where id = ? and organization_id = ?", String.class, r.itemId(), orgId);
        if (category.isEmpty()) throw new AccessDeniedException("access denied");
        if (!"feed".equals(category.get(0))) throw new IllegalArgumentException("item is not a feed item");
        if (r.dryMatterPct() == null && r.moisturePct() == null && r.crudeProteinPct() == null && r.meMjKg() == null
                && r.tdnPct() == null) {
            throw new IllegalArgumentException("give at least one nutrient figure");
        }
        UUID id;
        try {
            id = jdbc.queryForObject("""
                    insert into feed_nutrient_specs (farm_id, inv_item_id, effective_from, dry_matter_pct,
                        moisture_pct, crude_protein_pct, metabolizable_energy_mj_kg, tdn_pct, source, notes, created_by)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) returning id
                    """, UUID.class, farmId, r.itemId(), r.effectiveFrom(), r.dryMatterPct(), r.moisturePct(),
                    r.crudeProteinPct(), r.meMjKg(), r.tdnPct(), r.source() == null ? "manual" : r.source(),
                    r.notes() == null || r.notes().isBlank() ? null : r.notes().trim(), user);
        } catch (DuplicateKeyException e) {
            throw new ConflictException("this item already has a spec for that date");
        }
        return jdbc.queryForObject(SELECT + " where s.id = ?", FeedNutrientService::row, id);
    }

    private static FeedNutrientSpecDto row(ResultSet rs, int n) throws SQLException {
        return new FeedNutrientSpecDto(rs.getObject("id", UUID.class), rs.getObject("inv_item_id", UUID.class),
                rs.getString("code"), rs.getString("name"),
                rs.getObject("effective_from", java.time.LocalDate.class), rs.getBigDecimal("dry_matter_pct"),
                rs.getBigDecimal("moisture_pct"), rs.getBigDecimal("crude_protein_pct"),
                rs.getBigDecimal("metabolizable_energy_mj_kg"), rs.getBigDecimal("tdn_pct"), rs.getString("source"),
                rs.getString("notes"), rs.getObject("created_at", OffsetDateTime.class));
    }
}
