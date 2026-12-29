package com.bumi.agropastura.manure;

import com.bumi.agropastura.events.DomainEventPublisher;
import com.bumi.agropastura.manure.ManureDtos.SpreadDto;
import com.bumi.agropastura.manure.ManureDtos.SpreadRequest;
import com.bumi.agropastura.service.ConflictException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Raw manure or digestate spread straight onto a block: one draw from the lot, one {@code manure_to_soil} internal
 * transfer and one estimated nutrient credit, together. No batch is involved, so no batch cost changes; the transfer
 * stays unpriced. A percentage counts as kg of nutrient per 100 kg of solid or per 100 L of liquid.
 */
@Service
@RequiredArgsConstructor
public class ManureSpreadService {

    private final JdbcTemplate jdbc;
    private final ManureLotService lots;
    private final DomainEventPublisher events;

    private record Source(UUID traceLotId, UUID penId, String kind, String uom, BigDecimal n, BigDecimal p,
                          BigDecimal k) {
    }

    /** {@code r.id()} is the client's id of the transfer, so a repeat changes nothing. */
    @Transactional
    public SpreadDto spread(UUID farmId, UUID orgId, UUID lotId, UUID user, SpreadRequest r) {
        Source lot = jdbc.query("select trace_lot_id, pen_id, kind, uom_code, n_pct, p_pct, k_pct from manure_lots"
                                + " where id = ? and farm_id = ? for update",
                        (rs, i) -> new Source(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3),
                                rs.getString(4), rs.getBigDecimal(5), rs.getBigDecimal(6), rs.getBigDecimal(7)),
                        lotId, farmId)
                .stream().findFirst()
                .orElseThrow(() -> new AccessDeniedException("access denied"));
        if (jdbc.queryForList("select 1 from blocks where id = ? and farm_id = ?", r.blockId(), farmId).isEmpty()) {
            throw new AccessDeniedException("access denied");
        }
        BigDecimal quantity = r.quantity().setScale(4, RoundingMode.HALF_UP);

        List<Map<String, Object>> saved = jdbc.queryForList("select c.id, c.block_id = ? and c.manure_lot_id = ?"
                        + " and c.credit_date = ? and t.quantity = ? as same from fertilizer_nutrient_credits c"
                        + " join internal_transfers t on t.id = c.internal_transfer_id"
                        + " where c.internal_transfer_id = ? and c.farm_id = ?",
                r.blockId(), lotId, r.spreadOn(), quantity, r.id(), farmId);
        if (!saved.isEmpty()) {
            if (!Boolean.TRUE.equals(saved.get(0).get("same"))) throw new ConflictException("record id already used");
            return result(r.id(), (UUID) saved.get(0).get("id"), lotId);
        }
        // a nutrient that was never measured is unknown, not zero
        if (lot.n() == null || lot.p() == null || lot.k() == null) {
            throw new ConflictException("lot has no N, P and K analysis");
        }

        lots.draw(farmId, lotId, r.id(), "to_soil", quantity, r.id(), r.spreadOn(), null, user);
        jdbc.update("insert into internal_transfers (id, organization_id, farm_id, transfer_date, origin_domain,"
                        + " origin_entity_id, dest_domain, dest_entity_id, transfer_kind, item_label, quantity,"
                        + " uom_code, trace_lot_id, source_trace_lot_id, manure_lot_id, recorded_by)"
                        + " values (?,?,?,?,'livestock',?,'crop',?,'manure_to_soil',?,?,?,?,?,?,?)",
                r.id(), orgId, farmId, r.spreadOn(), lot.penId(), r.blockId(), lot.kind(), quantity, lot.uom(),
                lot.traceLotId(), lot.traceLotId(), lotId, user);
        UUID credit = UUID.randomUUID();
        jdbc.update("insert into fertilizer_nutrient_credits (id, farm_id, block_id, manure_lot_id,"
                        + " internal_transfer_id, credit_date, n_kg, p_kg, k_kg, pk_unit)"
                        + " values (?,?,?,?,?,?,?,?,?,?)",
                credit, farmId, r.blockId(), lotId, r.id(), r.spreadOn(), share(quantity, lot.n()),
                share(quantity, lot.p()), share(quantity, lot.k()), r.pkUnit());
        events.publish(farmId, DomainEventPublisher.FERTILIZER_CREDIT_POSTED, "internal_transfer", r.id(),
                Map.of("creditId", credit, "blockId", r.blockId(), "quantity", quantity));
        return result(r.id(), credit, lotId);
    }

    private SpreadDto result(UUID transferId, UUID creditId, UUID lotId) {
        return jdbc.queryForObject("select n_kg, p_kg, k_kg, (select sum(quantity) from manure_movements"
                        + " where lot_id = ?) from fertilizer_nutrient_credits where id = ?",
                (rs, i) -> new SpreadDto(transferId, creditId, rs.getBigDecimal(4), rs.getBigDecimal(1),
                        rs.getBigDecimal(2), rs.getBigDecimal(3)),
                lotId, creditId);
    }

    private static BigDecimal share(BigDecimal quantity, BigDecimal pct) {
        return quantity.multiply(pct).divide(BigDecimal.valueOf(100), 4, RoundingMode.HALF_UP);
    }
}
