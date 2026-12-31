package com.bumi.agropastura.commerce.partnership;

import com.bumi.agropastura.commerce.partnership.PartnershipDtos.*;
import com.bumi.agropastura.commerce.partnership.PartnershipMath.AdvanceLine;
import com.bumi.agropastura.commerce.partnership.PartnershipMath.ReturnLine;
import com.bumi.agropastura.commerce.partnership.PartnershipMath.SettlementCalc;
import com.bumi.agropastura.service.ConflictException;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Contract farming & livestock caretaking (kemitraan: inti-plasma & titip ternak / gaduhan).
 * Strictly gated by {@code commerce_b2b} and scope {@code commerce}.
 * Management settlement records ONLY — zero banking, zero payment execution.
 */
@Service
@RequiredArgsConstructor
public class PartnershipService {

    private final JdbcTemplate jdbc;

    // --------------------------------------------------------- Ownership helper (reused by core asset services)

    public static String normalizeOwnershipMode(String raw) {
        if (raw == null || raw.isBlank()) {
            return "own";
        }
        String mode = raw.trim();
        if (!"own".equals(mode) && !"inti_plasma".equals(mode) && !"gaduhan".equals(mode)) {
            throw new IllegalArgumentException("unsupported ownershipMode: " + mode);
        }
        return mode;
    }

    public static void validateAssetOwnership(JdbcTemplate jdbc, UUID farmId, String ownershipMode, UUID partnerId) {
        if ("own".equals(ownershipMode)) {
            if (partnerId != null) {
                throw new IllegalArgumentException("partnerId must be null when ownershipMode is 'own'");
            }
            return;
        }
        if (partnerId == null) {
            throw new IllegalArgumentException("partnerId is required when ownershipMode is '" + ownershipMode + "'");
        }
        Integer count = jdbc.queryForObject(
                "select count(*) from com_counterparties where farm_id = ? and id = ?",
                Integer.class, farmId, partnerId);
        if (count == null || count == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "partner counterparty not found");
        }
    }

    // --------------------------------------------------------- Summary

    public PartnershipSummaryDto summary(UUID farmId, boolean includePrices) {
        int activeAgreements = count(farmId,
                "select count(*) from com_partnerships where farm_id = ? and status = 'active'");
        int blocks = count(farmId,
                "select count(*) from blocks where farm_id = ? and ownership_mode <> 'own'");
        int herds = count(farmId,
                "select count(*) from animal_groups where farm_id = ? and ownership_mode <> 'own'");
        int ponds = count(farmId,
                "select count(*) from water_units where farm_id = ? and ownership_mode <> 'own'");
        int settlements = count(farmId,
                "select count(*) from com_partnership_settlements where farm_id = ?");

        BigDecimal totalAdvances = null;
        BigDecimal totalReturns = null;
        BigDecimal netEntitlement = null;

        if (includePrices) {
            totalAdvances = jdbc.queryForObject("""
                    select case
                             when exists (
                                 select 1 from com_partnership_advances a
                                  where a.farm_id = ? and a.voids_advance_id is null
                                    and not exists (select 1 from com_partnership_advances v
                                                     where v.farm_id = a.farm_id and v.voids_advance_id = a.id)
                                    and a.total_value_idr is null
                             ) then null
                             else coalesce((
                                 select sum(a.total_value_idr) from com_partnership_advances a
                                  where a.farm_id = ? and a.voids_advance_id is null
                                    and not exists (select 1 from com_partnership_advances v
                                                     where v.farm_id = a.farm_id and v.voids_advance_id = a.id)
                             ), 0)
                           end
                    """, BigDecimal.class, farmId, farmId);

            totalReturns = jdbc.queryForObject("""
                    select case
                             when exists (
                                 select 1 from com_partnership_returns r
                                  where r.farm_id = ? and r.voids_return_id is null
                                    and r.return_kind in ('harvest_buyback', 'profit_split')
                                    and not exists (select 1 from com_partnership_returns v
                                                     where v.farm_id = r.farm_id and v.voids_return_id = r.id)
                                    and r.gross_value_idr is null
                             ) then null
                             else coalesce((
                                 select sum(r.gross_value_idr) from com_partnership_returns r
                                  where r.farm_id = ? and r.voids_return_id is null
                                    and r.return_kind in ('harvest_buyback', 'profit_split')
                                    and not exists (select 1 from com_partnership_returns v
                                                     where v.farm_id = r.farm_id and v.voids_return_id = r.id)
                             ), 0)
                           end
                    """, BigDecimal.class, farmId, farmId);

            netEntitlement = jdbc.queryForObject("""
                    with latest as (
                        select distinct on (s.partnership_id) s.net_partner_entitlement_idr
                          from com_partnership_settlements s
                         where s.farm_id = ?
                           and not exists (
                               select 1 from com_partnership_settlements sup
                                where sup.farm_id = s.farm_id and sup.supersedes_settlement_id = s.id
                           )
                         order by s.partnership_id, s.created_at desc
                    )
                    select case
                             when exists (select 1 from latest where net_partner_entitlement_idr is null) then null
                             else coalesce((select sum(net_partner_entitlement_idr) from latest), 0)
                           end
                    """, BigDecimal.class, farmId);
        }

        return new PartnershipSummaryDto(
                activeAgreements, blocks, herds, ponds, settlements,
                totalAdvances, totalReturns, netEntitlement, !includePrices);
    }

    // --------------------------------------------------------- Assets & ownership

    public List<PartnerAssetOptionDto> listAssets(UUID farmId) {
        List<PartnerAssetOptionDto> out = new ArrayList<>();
        out.addAll(jdbc.query("""
                select 'block' as asset_type, b.id as asset_id, b.code, b.name,
                       b.ownership_mode, b.partner_id, cp.name as partner_name
                  from blocks b
                  left join com_counterparties cp on cp.id = b.partner_id and cp.farm_id = b.farm_id
                 where b.farm_id = ?
                 order by b.code
                """, this::mapAssetOption, farmId));
        out.addAll(jdbc.query("""
                select 'herd' as asset_type, g.id as asset_id, g.code, g.name,
                       g.ownership_mode, g.partner_id, cp.name as partner_name
                  from animal_groups g
                  left join com_counterparties cp on cp.id = g.partner_id and cp.farm_id = g.farm_id
                 where g.farm_id = ?
                 order by g.code
                """, this::mapAssetOption, farmId));
        out.addAll(jdbc.query("""
                select 'pond' as asset_type, w.id as asset_id, w.code, w.name,
                       w.ownership_mode, w.partner_id, cp.name as partner_name
                  from water_units w
                  left join com_counterparties cp on cp.id = w.partner_id and cp.farm_id = w.farm_id
                 where w.farm_id = ?
                 order by w.code
                """, this::mapAssetOption, farmId));
        return out;
    }

    @Transactional
    public PartnerAssetOptionDto updateAssetOwnership(
            UUID farmId, String assetType, UUID assetId, AssetOwnershipUpdateRequest req) {
        String table = assetTable(assetType);
        String mode = normalizeOwnershipMode(req.ownershipMode());
        validateAssetOwnership(jdbc, farmId, mode, req.partnerId());

        int updated = jdbc.update(
                "update " + table + " set ownership_mode = ?, partner_id = ? where farm_id = ? and id = ?",
                mode, req.partnerId(), farmId, assetId);
        if (updated == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "asset not found");
        }
        return jdbc.queryForObject(
                "select ? as asset_type, t.id as asset_id, t.code, t.name, t.ownership_mode, t.partner_id, cp.name as partner_name"
                        + " from " + table + " t"
                        + " left join com_counterparties cp on cp.id = t.partner_id and cp.farm_id = t.farm_id"
                        + " where t.farm_id = ? and t.id = ?",
                this::mapAssetOption, assetType, farmId, assetId);
    }

    // --------------------------------------------------------- Partnerships

    public List<PartnershipDto> listPartnerships(UUID farmId, boolean includePrices) {
        List<PartnershipDto> rows = jdbc.query("""
                select p.id, p.farm_id, p.agreement_code, p.scheme,
                       p.partner_id, cp.code as partner_code, cp.name as partner_name,
                       p.asset_type, p.asset_id,
                       case p.asset_type
                           when 'block' then (select b.code from blocks b where b.id = p.asset_id and b.farm_id = p.farm_id)
                           when 'herd'  then (select g.code from animal_groups g where g.id = p.asset_id and g.farm_id = p.farm_id)
                           when 'pond'  then (select w.code from water_units w where w.id = p.asset_id and w.farm_id = p.farm_id)
                       end as asset_code,
                       case p.asset_type
                           when 'block' then (select b.name from blocks b where b.id = p.asset_id and b.farm_id = p.farm_id)
                           when 'herd'  then (select g.name from animal_groups g where g.id = p.asset_id and g.farm_id = p.farm_id)
                           when 'pond'  then (select w.name from water_units w where w.id = p.asset_id and w.farm_id = p.farm_id)
                       end as asset_name,
                       p.commodity_code, p.start_date, p.end_date,
                       p.buyback_unit_price_idr, p.buyback_uom_code,
                       p.partner_profit_share_pct, p.partner_offspring_share_pct,
                       p.offspring_split_rule, p.status, p.notes, p.created_at
                  from com_partnerships p
                  join com_counterparties cp on cp.id = p.partner_id and cp.farm_id = p.farm_id
                 where p.farm_id = ?
                 order by p.start_date desc, p.agreement_code
                 limit 500
                """, this::mapPartnership, farmId);
        if (includePrices) return rows;
        return rows.stream().map(PartnershipService::maskPartnership).toList();
    }

    @Transactional
    public PartnershipDto createPartnership(UUID farmId, UUID orgId, PartnershipCreateRequest req, UUID actor) {
        if (req.endDate() != null && req.endDate().isBefore(req.startDate())) {
            throw new IllegalArgumentException("endDate cannot be before startDate");
        }
        validateAssetOwnership(jdbc, farmId, req.scheme(), req.partnerId());
        String table = assetTable(req.assetType());
        Integer assetExists = jdbc.queryForObject(
                "select count(*) from " + table + " where farm_id = ? and id = ?",
                Integer.class, farmId, req.assetId());
        if (assetExists == null || assetExists == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "asset not found in farm");
        }

        String status = req.status() == null || req.status().isBlank() ? "active" : req.status();
        UUID id = UUID.randomUUID();
        try {
            jdbc.update("""
                    insert into com_partnerships (
                        id, organization_id, farm_id, agreement_code, scheme, partner_id,
                        asset_type, asset_id, commodity_code, start_date, end_date,
                        buyback_unit_price_idr, buyback_uom_code,
                        partner_profit_share_pct, partner_offspring_share_pct, offspring_split_rule,
                        status, notes, created_by
                    ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    id, orgId, farmId, req.agreementCode().trim(), req.scheme(), req.partnerId(),
                    req.assetType(), req.assetId(), req.commodityCode().trim(),
                    Date.valueOf(req.startDate()), toSqlDate(req.endDate()),
                    req.buybackUnitPriceIdr(), blankToNull(req.buybackUomCode()),
                    req.partnerProfitSharePct(), req.partnerOffspringSharePct(), blankToNull(req.offspringSplitRule()),
                    status, blankToNull(req.notes()), actor);
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException("partnership agreement code already exists or invalid reference");
        }

        if ("active".equals(status)) {
            jdbc.update("update " + table + " set ownership_mode = ?, partner_id = ? where farm_id = ? and id = ?",
                    req.scheme(), req.partnerId(), farmId, req.assetId());
        }
        return getPartnership(farmId, id);
    }

    @Transactional
    public PartnershipDto updatePartnershipStatus(UUID farmId, UUID partnershipId, String status) {
        PartnershipDto current = getPartnership(farmId, partnershipId);
        jdbc.update("update com_partnerships set status = ? where farm_id = ? and id = ?",
                status, farmId, partnershipId);
        if ("active".equals(status)) {
            String table = assetTable(current.assetType());
            jdbc.update("update " + table + " set ownership_mode = ?, partner_id = ? where farm_id = ? and id = ?",
                    current.scheme(), current.partnerId(), farmId, current.assetId());
        }
        return getPartnership(farmId, partnershipId);
    }

    // --------------------------------------------------------- Advances (append-only)

    public List<PartnershipAdvanceDto> listAdvances(UUID farmId, UUID partnershipId, boolean includePrices) {
        getPartnership(farmId, partnershipId);
        List<PartnershipAdvanceDto> rows = jdbc.query("""
                select a.id, a.farm_id, a.partnership_id, a.advance_code, a.category, a.item_name,
                       a.quantity, a.uom_code, a.unit_value_idr, a.total_value_idr,
                       a.issued_on, a.voids_advance_id,
                       exists (select 1 from com_partnership_advances v
                                where v.farm_id = a.farm_id and v.voids_advance_id = a.id) as voided,
                       a.notes, a.created_at
                  from com_partnership_advances a
                 where a.farm_id = ? and a.partnership_id = ?
                 order by a.issued_on desc, a.created_at desc
                 limit 500
                """, this::mapAdvance, farmId, partnershipId);
        if (includePrices) return rows;
        return rows.stream().map(a -> new PartnershipAdvanceDto(
                a.id(), a.farmId(), a.partnershipId(), a.advanceCode(), a.category(), a.itemName(),
                a.quantity(), a.uomCode(), null, null, a.issuedOn(), a.voidsAdvanceId(), a.voided(),
                a.notes(), a.createdAt())).toList();
    }

    @Transactional
    public PartnershipAdvanceDto recordAdvance(
            UUID farmId, UUID orgId, UUID partnershipId, PartnershipAdvanceCreateRequest req, UUID actor) {
        getPartnership(farmId, partnershipId);
        if (req.voidsAdvanceId() != null) {
            Integer ok = jdbc.queryForObject(
                    "select count(*) from com_partnership_advances where farm_id = ? and partnership_id = ? and id = ? and voids_advance_id is null",
                    Integer.class, farmId, partnershipId, req.voidsAdvanceId());
            if (ok == null || ok == 0) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "advance to void not found");
            }
        }
        BigDecimal total = PartnershipMath.computeAdvanceTotal(req.quantity(), req.unitValueIdr());
        UUID id = UUID.randomUUID();
        try {
            jdbc.update("""
                    insert into com_partnership_advances (
                        id, organization_id, farm_id, partnership_id, advance_code, category,
                        item_name, quantity, uom_code, unit_value_idr, total_value_idr,
                        issued_on, voids_advance_id, notes, recorded_by
                    ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    id, orgId, farmId, partnershipId, req.advanceCode().trim(), req.category(),
                    req.itemName().trim(), req.quantity(), req.uomCode().trim(),
                    req.unitValueIdr(), total, Date.valueOf(req.issuedOn()),
                    req.voidsAdvanceId(), blankToNull(req.notes()), actor);
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException("advance code already exists, already voided, or invalid UOM");
        }
        return jdbc.queryForObject("""
                select a.id, a.farm_id, a.partnership_id, a.advance_code, a.category, a.item_name,
                       a.quantity, a.uom_code, a.unit_value_idr, a.total_value_idr,
                       a.issued_on, a.voids_advance_id, false as voided, a.notes, a.created_at
                  from com_partnership_advances a
                 where a.farm_id = ? and a.id = ?
                """, this::mapAdvance, farmId, id);
    }

    // --------------------------------------------------------- Returns (append-only)

    public List<PartnershipReturnDto> listReturns(UUID farmId, UUID partnershipId, boolean includePrices) {
        getPartnership(farmId, partnershipId);
        List<PartnershipReturnDto> rows = jdbc.query("""
                select r.id, r.farm_id, r.partnership_id, r.return_code, r.return_kind, r.recorded_on,
                       r.product_code, r.quantity, r.uom_code, r.unit_price_idr, r.gross_value_idr,
                       r.offspring_total_head, r.offspring_partner_head, r.offspring_owner_head,
                       r.voids_return_id,
                       exists (select 1 from com_partnership_returns v
                                where v.farm_id = r.farm_id and v.voids_return_id = r.id) as voided,
                       r.notes, r.created_at
                  from com_partnership_returns r
                 where r.farm_id = ? and r.partnership_id = ?
                 order by r.recorded_on desc, r.created_at desc
                 limit 500
                """, this::mapReturn, farmId, partnershipId);
        if (includePrices) return rows;
        return rows.stream().map(r -> new PartnershipReturnDto(
                r.id(), r.farmId(), r.partnershipId(), r.returnCode(), r.returnKind(), r.recordedOn(),
                r.productCode(), r.quantity(), r.uomCode(), null, null,
                r.offspringTotalHead(), r.offspringPartnerHead(), r.offspringOwnerHead(),
                r.voidsReturnId(), r.voided(), r.notes(), r.createdAt())).toList();
    }

    @Transactional
    public PartnershipReturnDto recordReturn(
            UUID farmId, UUID orgId, UUID partnershipId, PartnershipReturnCreateRequest req, UUID actor) {
        getPartnership(farmId, partnershipId);
        if (req.voidsReturnId() != null) {
            Integer ok = jdbc.queryForObject(
                    "select count(*) from com_partnership_returns where farm_id = ? and partnership_id = ? and id = ? and voids_return_id is null",
                    Integer.class, farmId, partnershipId, req.voidsReturnId());
            if (ok == null || ok == 0) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "return to void not found");
            }
        }

        BigDecimal grossValue = req.grossValueIdr();
        if ("harvest_buyback".equals(req.returnKind())) {
            if (req.quantity() == null || req.uomCode() == null || req.uomCode().isBlank()) {
                throw new IllegalArgumentException("quantity and uomCode are required for harvest_buyback");
            }
            if (grossValue == null) {
                grossValue = PartnershipMath.computeBuybackGross(req.quantity(), req.unitPriceIdr());
            }
        } else if ("offspring_split".equals(req.returnKind())) {
            if (req.offspringTotalHead() == null || req.offspringPartnerHead() == null || req.offspringOwnerHead() == null) {
                throw new IllegalArgumentException("offspringTotalHead, offspringPartnerHead, and offspringOwnerHead are required for offspring_split");
            }
            PartnershipMath.validateOffspringSplit(
                    req.offspringTotalHead(), req.offspringPartnerHead(), req.offspringOwnerHead());
        } else if ("profit_split".equals(req.returnKind())) {
            if (grossValue == null && req.quantity() != null && req.unitPriceIdr() != null) {
                grossValue = PartnershipMath.computeBuybackGross(req.quantity(), req.unitPriceIdr());
            }
        }

        UUID id = UUID.randomUUID();
        try {
            jdbc.update("""
                    insert into com_partnership_returns (
                        id, organization_id, farm_id, partnership_id, return_code, return_kind,
                        recorded_on, product_code, quantity, uom_code, unit_price_idr, gross_value_idr,
                        offspring_total_head, offspring_partner_head, offspring_owner_head,
                        voids_return_id, notes, recorded_by
                    ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    id, orgId, farmId, partnershipId, req.returnCode().trim(), req.returnKind(),
                    Date.valueOf(req.recordedOn()), blankToNull(req.productCode()),
                    req.quantity(), blankToNull(req.uomCode()), req.unitPriceIdr(), grossValue,
                    req.offspringTotalHead(), req.offspringPartnerHead(), req.offspringOwnerHead(),
                    req.voidsReturnId(), blankToNull(req.notes()), actor);
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException("return code already exists, already voided, or invalid reference");
        }
        return jdbc.queryForObject("""
                select r.id, r.farm_id, r.partnership_id, r.return_code, r.return_kind, r.recorded_on,
                       r.product_code, r.quantity, r.uom_code, r.unit_price_idr, r.gross_value_idr,
                       r.offspring_total_head, r.offspring_partner_head, r.offspring_owner_head,
                       r.voids_return_id, false as voided, r.notes, r.created_at
                  from com_partnership_returns r
                 where r.farm_id = ? and r.id = ?
                """, this::mapReturn, farmId, id);
    }

    // --------------------------------------------------------- Settlements (append-only, management record only)

    public List<PartnershipSettlementDto> listSettlements(UUID farmId, UUID partnershipId) {
        getPartnership(farmId, partnershipId);
        return jdbc.query("""
                select id, farm_id, partnership_id, settlement_code, period_start, period_end, scheme,
                       advance_count, return_count, unpriced_item_count,
                       total_advances_idr, total_gross_returns_idr, net_profit_idr,
                       partner_profit_share_pct, partner_share_idr, owner_share_idr,
                       net_partner_entitlement_idr,
                       offspring_total_head, offspring_partner_head, offspring_owner_head,
                       supersedes_settlement_id, notes, created_at
                  from com_partnership_settlements
                 where farm_id = ? and partnership_id = ?
                 order by created_at desc
                 limit 200
                """, this::mapSettlement, farmId, partnershipId);
    }

    @Transactional
    public PartnershipSettlementDto createSettlement(
            UUID farmId, UUID orgId, UUID partnershipId, PartnershipSettlementCreateRequest req, UUID actor) {
        if (req.periodEnd().isBefore(req.periodStart())) {
            throw new IllegalArgumentException("periodEnd cannot be before periodStart");
        }
        PartnershipDto p = getPartnership(farmId, partnershipId);
        if (req.supersedesSettlementId() != null) {
            Integer ok = jdbc.queryForObject(
                    "select count(*) from com_partnership_settlements where farm_id = ? and partnership_id = ? and id = ?",
                    Integer.class, farmId, partnershipId, req.supersedesSettlementId());
            if (ok == null || ok == 0) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "settlement to supersede not found");
            }
        }

        List<AdvanceLine> advances = jdbc.query("""
                select id, voids_advance_id, total_value_idr
                  from com_partnership_advances
                 where farm_id = ? and partnership_id = ?
                   and issued_on between ? and ?
                """,
                (rs, i) -> new AdvanceLine(
                        rs.getObject("id", UUID.class),
                        rs.getObject("voids_advance_id", UUID.class),
                        rs.getBigDecimal("total_value_idr")),
                farmId, partnershipId, Date.valueOf(req.periodStart()), Date.valueOf(req.periodEnd()));

        List<ReturnLine> returns = jdbc.query("""
                select id, voids_return_id, return_kind, gross_value_idr,
                       offspring_total_head, offspring_partner_head, offspring_owner_head
                  from com_partnership_returns
                 where farm_id = ? and partnership_id = ?
                   and recorded_on between ? and ?
                """,
                (rs, i) -> new ReturnLine(
                        rs.getObject("id", UUID.class),
                        rs.getObject("voids_return_id", UUID.class),
                        rs.getString("return_kind"),
                        rs.getBigDecimal("gross_value_idr"),
                        (Integer) rs.getObject("offspring_total_head"),
                        (Integer) rs.getObject("offspring_partner_head"),
                        (Integer) rs.getObject("offspring_owner_head")),
                farmId, partnershipId, Date.valueOf(req.periodStart()), Date.valueOf(req.periodEnd()));

        SettlementCalc calc = PartnershipMath.computeSettlement(
                p.scheme(), p.partnerProfitSharePct(), advances, returns);

        UUID id = UUID.randomUUID();
        try {
            jdbc.update("""
                    insert into com_partnership_settlements (
                        id, organization_id, farm_id, partnership_id, settlement_code,
                        period_start, period_end, scheme,
                        advance_count, return_count, unpriced_item_count,
                        total_advances_idr, total_gross_returns_idr, net_profit_idr,
                        partner_profit_share_pct, partner_share_idr, owner_share_idr,
                        net_partner_entitlement_idr,
                        offspring_total_head, offspring_partner_head, offspring_owner_head,
                        supersedes_settlement_id, notes, recorded_by
                    ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    id, orgId, farmId, partnershipId, req.settlementCode().trim(),
                    Date.valueOf(req.periodStart()), Date.valueOf(req.periodEnd()), p.scheme(),
                    calc.advanceCount(), calc.returnCount(), calc.unpricedItemCount(),
                    calc.totalAdvancesIdr(), calc.totalGrossReturnsIdr(), calc.netProfitIdr(),
                    p.partnerProfitSharePct(), calc.partnerShareIdr(), calc.ownerShareIdr(),
                    calc.netPartnerEntitlementIdr(),
                    calc.offspringTotalHead(), calc.offspringPartnerHead(), calc.offspringOwnerHead(),
                    req.supersedesSettlementId(), blankToNull(req.notes()), actor);
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException("settlement code already exists");
        }

        return jdbc.queryForObject("""
                select id, farm_id, partnership_id, settlement_code, period_start, period_end, scheme,
                       advance_count, return_count, unpriced_item_count,
                       total_advances_idr, total_gross_returns_idr, net_profit_idr,
                       partner_profit_share_pct, partner_share_idr, owner_share_idr,
                       net_partner_entitlement_idr,
                       offspring_total_head, offspring_partner_head, offspring_owner_head,
                       supersedes_settlement_id, notes, created_at
                  from com_partnership_settlements
                 where farm_id = ? and id = ?
                """, this::mapSettlement, farmId, id);
    }

    // --------------------------------------------------------- Internals

    private PartnershipDto getPartnership(UUID farmId, UUID partnershipId) {
        List<PartnershipDto> rows = jdbc.query("""
                select p.id, p.farm_id, p.agreement_code, p.scheme,
                       p.partner_id, cp.code as partner_code, cp.name as partner_name,
                       p.asset_type, p.asset_id,
                       case p.asset_type
                           when 'block' then (select b.code from blocks b where b.id = p.asset_id and b.farm_id = p.farm_id)
                           when 'herd'  then (select g.code from animal_groups g where g.id = p.asset_id and g.farm_id = p.farm_id)
                           when 'pond'  then (select w.code from water_units w where w.id = p.asset_id and w.farm_id = p.farm_id)
                       end as asset_code,
                       case p.asset_type
                           when 'block' then (select b.name from blocks b where b.id = p.asset_id and b.farm_id = p.farm_id)
                           when 'herd'  then (select g.name from animal_groups g where g.id = p.asset_id and g.farm_id = p.farm_id)
                           when 'pond'  then (select w.name from water_units w where w.id = p.asset_id and w.farm_id = p.farm_id)
                       end as asset_name,
                       p.commodity_code, p.start_date, p.end_date,
                       p.buyback_unit_price_idr, p.buyback_uom_code,
                       p.partner_profit_share_pct, p.partner_offspring_share_pct,
                       p.offspring_split_rule, p.status, p.notes, p.created_at
                  from com_partnerships p
                  join com_counterparties cp on cp.id = p.partner_id and cp.farm_id = p.farm_id
                 where p.farm_id = ? and p.id = ?
                """, this::mapPartnership, farmId, partnershipId);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "partnership not found");
        }
        return rows.get(0);
    }

    private static String assetTable(String assetType) {
        return switch (assetType) {
            case "block" -> "blocks";
            case "herd" -> "animal_groups";
            case "pond" -> "water_units";
            default -> throw new IllegalArgumentException("unsupported assetType: " + assetType);
        };
    }

    private static PartnershipDto maskPartnership(PartnershipDto p) {
        return new PartnershipDto(
                p.id(), p.farmId(), p.agreementCode(), p.scheme(),
                p.partnerId(), p.partnerCode(), p.partnerName(),
                p.assetType(), p.assetId(), p.assetCode(), p.assetName(),
                p.commodityCode(), p.startDate(), p.endDate(),
                null, p.buybackUomCode(),
                p.partnerProfitSharePct(), p.partnerOffspringSharePct(), p.offspringSplitRule(),
                p.status(), p.notes(), p.createdAt());
    }

    private PartnerAssetOptionDto mapAssetOption(ResultSet rs, int rowNum) throws SQLException {
        return new PartnerAssetOptionDto(
                rs.getString("asset_type"),
                rs.getObject("asset_id", UUID.class),
                rs.getString("code"),
                rs.getString("name"),
                rs.getString("ownership_mode"),
                rs.getObject("partner_id", UUID.class),
                rs.getString("partner_name"));
    }

    private PartnershipDto mapPartnership(ResultSet rs, int rowNum) throws SQLException {
        return new PartnershipDto(
                rs.getObject("id", UUID.class),
                rs.getObject("farm_id", UUID.class),
                rs.getString("agreement_code"),
                rs.getString("scheme"),
                rs.getObject("partner_id", UUID.class),
                rs.getString("partner_code"),
                rs.getString("partner_name"),
                rs.getString("asset_type"),
                rs.getObject("asset_id", UUID.class),
                rs.getString("asset_code"),
                rs.getString("asset_name"),
                rs.getString("commodity_code"),
                toLocalDate(rs.getDate("start_date")),
                toLocalDate(rs.getDate("end_date")),
                rs.getBigDecimal("buyback_unit_price_idr"),
                rs.getString("buyback_uom_code"),
                rs.getBigDecimal("partner_profit_share_pct"),
                rs.getBigDecimal("partner_offspring_share_pct"),
                rs.getString("offspring_split_rule"),
                rs.getString("status"),
                rs.getString("notes"),
                toInstant(rs.getTimestamp("created_at")));
    }

    private PartnershipAdvanceDto mapAdvance(ResultSet rs, int rowNum) throws SQLException {
        return new PartnershipAdvanceDto(
                rs.getObject("id", UUID.class),
                rs.getObject("farm_id", UUID.class),
                rs.getObject("partnership_id", UUID.class),
                rs.getString("advance_code"),
                rs.getString("category"),
                rs.getString("item_name"),
                rs.getBigDecimal("quantity"),
                rs.getString("uom_code"),
                rs.getBigDecimal("unit_value_idr"),
                rs.getBigDecimal("total_value_idr"),
                toLocalDate(rs.getDate("issued_on")),
                rs.getObject("voids_advance_id", UUID.class),
                rs.getBoolean("voided"),
                rs.getString("notes"),
                toInstant(rs.getTimestamp("created_at")));
    }

    private PartnershipReturnDto mapReturn(ResultSet rs, int rowNum) throws SQLException {
        return new PartnershipReturnDto(
                rs.getObject("id", UUID.class),
                rs.getObject("farm_id", UUID.class),
                rs.getObject("partnership_id", UUID.class),
                rs.getString("return_code"),
                rs.getString("return_kind"),
                toLocalDate(rs.getDate("recorded_on")),
                rs.getString("product_code"),
                rs.getBigDecimal("quantity"),
                rs.getString("uom_code"),
                rs.getBigDecimal("unit_price_idr"),
                rs.getBigDecimal("gross_value_idr"),
                (Integer) rs.getObject("offspring_total_head"),
                (Integer) rs.getObject("offspring_partner_head"),
                (Integer) rs.getObject("offspring_owner_head"),
                rs.getObject("voids_return_id", UUID.class),
                rs.getBoolean("voided"),
                rs.getString("notes"),
                toInstant(rs.getTimestamp("created_at")));
    }

    private PartnershipSettlementDto mapSettlement(ResultSet rs, int rowNum) throws SQLException {
        return new PartnershipSettlementDto(
                rs.getObject("id", UUID.class),
                rs.getObject("farm_id", UUID.class),
                rs.getObject("partnership_id", UUID.class),
                rs.getString("settlement_code"),
                toLocalDate(rs.getDate("period_start")),
                toLocalDate(rs.getDate("period_end")),
                rs.getString("scheme"),
                rs.getInt("advance_count"),
                rs.getInt("return_count"),
                rs.getInt("unpriced_item_count"),
                rs.getBigDecimal("total_advances_idr"),
                rs.getBigDecimal("total_gross_returns_idr"),
                rs.getBigDecimal("net_profit_idr"),
                rs.getBigDecimal("partner_profit_share_pct"),
                rs.getBigDecimal("partner_share_idr"),
                rs.getBigDecimal("owner_share_idr"),
                rs.getBigDecimal("net_partner_entitlement_idr"),
                rs.getInt("offspring_total_head"),
                rs.getInt("offspring_partner_head"),
                rs.getInt("offspring_owner_head"),
                rs.getObject("supersedes_settlement_id", UUID.class),
                rs.getString("notes"),
                toInstant(rs.getTimestamp("created_at")));
    }

    private int count(UUID farmId, String sql) {
        Integer n = jdbc.queryForObject(sql, Integer.class, farmId);
        return n == null ? 0 : n;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static Date toSqlDate(LocalDate d) {
        return d == null ? null : Date.valueOf(d);
    }

    private static LocalDate toLocalDate(Date d) {
        return d == null ? null : d.toLocalDate();
    }

    private static Instant toInstant(Timestamp ts) {
        return ts == null ? null : ts.toInstant();
    }
}
