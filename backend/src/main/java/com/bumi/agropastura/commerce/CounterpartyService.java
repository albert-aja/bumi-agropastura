package com.bumi.agropastura.commerce;

import com.bumi.agropastura.commerce.CommerceDtos.*;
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
import java.util.*;
import static com.bumi.agropastura.commerce.CommerceMath.*;
import static com.bumi.agropastura.commerce.CommerceRows.*;

/** Counterparties, contracts, and quotes. */
@Service
@RequiredArgsConstructor
public class CounterpartyService {

    private final JdbcTemplate jdbc;
    private final CommerceRows rows;

    // --------------------------------------------------------- Slice 14: Counterparties, Contracts, Quotes

    public List<CounterpartyDto> listCounterparties(UUID farmId) {
        return jdbc.query("""
                select id, farm_id, code, name, party_kind, tax_id, contact_name, phone, email,
                       address, payment_terms_days, active, notes, created_at
                  from com_counterparties
                 where farm_id = ?
                 order by active desc, code
                 limit 500
                """, rows::mapCounterparty, farmId);
    }

    @Transactional
    public CounterpartyDto createCounterparty(UUID farmId, UUID orgId, CounterpartyCreateRequest req, UUID actor) {
        UUID id = UUID.randomUUID();
        try {
            jdbc.update("""
                    insert into com_counterparties (
                        id, organization_id, farm_id, code, name, party_kind, tax_id, contact_name,
                        phone, email, address, payment_terms_days, notes, created_by
                    ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, id, orgId, farmId, req.code().trim(), req.name().trim(), req.partyKind(),
                    blankToNull(req.taxId()), blankToNull(req.contactName()), blankToNull(req.phone()),
                    blankToNull(req.email()), blankToNull(req.address()), req.paymentTermsDays(),
                    blankToNull(req.notes()), actor);
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException("counterparty code already exists");
        }
        return getCounterparty(farmId, id);
    }

    @Transactional
    public CounterpartyDto updateCounterparty(UUID farmId, UUID counterpartyId, CounterpartyUpdateRequest req) {
        CounterpartyDto current = getCounterparty(farmId, counterpartyId);
        jdbc.update("""
                update com_counterparties
                   set name = ?, party_kind = ?, tax_id = ?, contact_name = ?, phone = ?,
                       email = ?, address = ?, payment_terms_days = ?, active = ?, notes = ?
                 where farm_id = ? and id = ?
                """,
                req.name() == null ? current.name() : req.name().trim(),
                req.partyKind() == null ? current.partyKind() : req.partyKind(),
                req.taxId() == null ? current.taxId() : blankToNull(req.taxId()),
                req.contactName() == null ? current.contactName() : blankToNull(req.contactName()),
                req.phone() == null ? current.phone() : blankToNull(req.phone()),
                req.email() == null ? current.email() : blankToNull(req.email()),
                req.address() == null ? current.address() : blankToNull(req.address()),
                req.paymentTermsDays() == null ? current.paymentTermsDays() : req.paymentTermsDays(),
                req.active() == null ? current.active() : req.active(),
                req.notes() == null ? current.notes() : blankToNull(req.notes()),
                farmId, counterpartyId);
        return getCounterparty(farmId, counterpartyId);
    }

    public List<ContractDto> listContracts(UUID farmId) {
        return jdbc.query("""
                select c.id, c.farm_id, c.contract_code, c.direction, c.counterparty_id, cp.name as counterparty_name,
                       c.product_code, c.uom_code, c.unit_price_idr, c.min_qty, c.max_qty,
                       c.valid_from, c.valid_to, c.status, c.notes, c.created_at
                  from com_contracts c
                  join com_counterparties cp on cp.id = c.counterparty_id and cp.farm_id = c.farm_id
                 where c.farm_id = ?
                 order by c.valid_from desc, c.contract_code
                 limit 500
                """, rows::mapContract, farmId);
    }

    @Transactional
    public ContractDto createContract(UUID farmId, UUID orgId, ContractCreateRequest req, UUID actor) {
        rows.requireCounterparty(farmId, req.counterpartyId());
        if (req.validTo() != null && req.validTo().isBefore(req.validFrom())) {
            throw new IllegalArgumentException("validTo must be >= validFrom");
        }
        if (req.minQty() != null && req.maxQty() != null && req.maxQty().compareTo(req.minQty()) < 0) {
            throw new IllegalArgumentException("maxQty must be >= minQty");
        }
        UUID id = UUID.randomUUID();
        try {
            jdbc.update("""
                    insert into com_contracts (
                        id, organization_id, farm_id, contract_code, direction, counterparty_id,
                        product_code, uom_code, unit_price_idr, min_qty, max_qty, valid_from, valid_to,
                        notes, created_by
                    ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, id, orgId, farmId, req.contractCode().trim(), req.direction(), req.counterpartyId(),
                    req.productCode().trim(), req.uomCode().trim(), req.unitPriceIdr(), req.minQty(), req.maxQty(),
                    Date.valueOf(req.validFrom()), req.validTo() == null ? null : Date.valueOf(req.validTo()),
                    blankToNull(req.notes()), actor);
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException("contract code or unit invalid");
        }
        return getContract(farmId, id);
    }

    @Transactional
    public ContractDto updateContractStatus(UUID farmId, UUID contractId, String status) {
        if (!Set.of("draft", "active", "expired", "cancelled").contains(status)) {
            throw new IllegalArgumentException("invalid contract status: " + status);
        }
        int updated = jdbc.update("update com_contracts set status = ? where farm_id = ? and id = ?",
                status, farmId, contractId);
        if (updated == 0) throw new IllegalArgumentException("contract not found");
        return getContract(farmId, contractId);
    }

    public List<QuoteDto> listQuotes(UUID farmId) {
        return jdbc.query("""
                select q.id, q.farm_id, q.quote_code, q.direction, q.counterparty_id, cp.name as counterparty_name,
                       q.contract_id, q.product_code, q.quantity, q.uom_code, q.unit_price_idr, q.total_amount_idr,
                       q.valid_until, q.status, q.notes, q.created_at
                  from com_quotes q
                  join com_counterparties cp on cp.id = q.counterparty_id and cp.farm_id = q.farm_id
                 where q.farm_id = ?
                 order by q.created_at desc
                 limit 500
                """, rows::mapQuote, farmId);
    }

    @Transactional
    public QuoteDto createQuote(UUID farmId, UUID orgId, QuoteCreateRequest req, UUID actor) {
        rows.requireCounterparty(farmId, req.counterpartyId());
        if (req.contractId() != null) rows.requireContract(farmId, req.contractId());
        BigDecimal total = computeOrderLineTotal(req.quantity(), req.unitPriceIdr());
        UUID id = UUID.randomUUID();
        try {
            jdbc.update("""
                    insert into com_quotes (
                        id, organization_id, farm_id, quote_code, direction, counterparty_id, contract_id,
                        product_code, quantity, uom_code, unit_price_idr, total_amount_idr, valid_until,
                        notes, created_by
                    ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, id, orgId, farmId, req.quoteCode().trim(), req.direction(), req.counterpartyId(),
                    req.contractId(), req.productCode().trim(), req.quantity(), req.uomCode().trim(),
                    req.unitPriceIdr(), total, req.validUntil() == null ? null : Date.valueOf(req.validUntil()),
                    blankToNull(req.notes()), actor);
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException("quote code or unit invalid");
        }
        QuoteDto base = getQuote(farmId, id);
        if (!"sale".equals(req.direction()) || req.unitPriceIdr() == null) {
            return base;
        }
        return attachBreakevenWarning(base, orgId);
    }

    private QuoteDto attachBreakevenWarning(QuoteDto q, UUID orgId) {
        Boolean agEnabled = jdbc.query(
                "select enabled from org_module_configs where organization_id = ? and module_key = 'ag_business'",
                (rs, i) -> rs.getBoolean(1), orgId).stream().findFirst().orElse(false);
        if (!Boolean.TRUE.equals(agEnabled)) {
            return q;
        }
        // Match latest accepted costing.batch run for the lot code (or latest accepted farm costing run).
        List<String> outputs = jdbc.queryForList("""
                select cr.outputs::text
                  from calculation_results cr
                  left join trace_lots tl
                    on cr.subject_type = 'lot' and cr.subject_id = tl.id and tl.farm_id = cr.farm_id
                 where cr.farm_id = ?
                   and cr.module_key = 'costing.batch'
                   and cr.is_latest_accepted = true
                   and tl.lot_code = ?
                 order by cr.period_end desc, cr.created_at desc
                 limit 1
                """, String.class, q.farmId(), q.productCode());
        if (outputs.isEmpty()) {
            return q;
        }
        BigDecimal breakeven = extractBreakevenPrice(outputs.get(0));
        if (breakeven != null && q.unitPriceIdr() != null && q.unitPriceIdr().compareTo(breakeven) < 0) {
            return new QuoteDto(
                    q.id(), q.farmId(), q.quoteCode(), q.direction(), q.counterpartyId(),
                    q.counterpartyName(), q.contractId(), q.productCode(), q.quantity(), q.uomCode(),
                    q.unitPriceIdr(), q.totalAmountIdr(), q.validUntil(), q.status(), q.notes(),
                    q.createdAt(), "QUOTE_BELOW_BREAKEVEN", breakeven);
        }
        return q;
    }

    private static BigDecimal extractBreakevenPrice(String jsonText) {
        if (jsonText == null || jsonText.isBlank()) return null;
        try {
            com.fasterxml.jackson.databind.JsonNode node = new com.fasterxml.jackson.databind.ObjectMapper().readTree(jsonText);
            com.fasterxml.jackson.databind.JsonNode val = node.hasNonNull("breakevenPricePerKg")
                    ? node.get("breakevenPricePerKg")
                    : node.get("breakeven_price_per_kg");
            if (val != null && val.isNumber()) {
                return val.decimalValue();
            }
        } catch (Exception ignored) {
            // unreadable JSON -> omit advisory warning
        }
        return null;
    }

    @Transactional
    public QuoteDto updateQuoteStatus(UUID farmId, UUID quoteId, String status) {
        if (!Set.of("draft", "sent", "accepted", "rejected", "expired").contains(status)) {
            throw new IllegalArgumentException("invalid quote status: " + status);
        }
        int updated = jdbc.update("update com_quotes set status = ? where farm_id = ? and id = ?",
                status, farmId, quoteId);
        if (updated == 0) throw new IllegalArgumentException("quote not found");
        return getQuote(farmId, quoteId);
    }

    private CounterpartyDto getCounterparty(UUID farmId, UUID id) {
        return jdbc.query("""
                select id, farm_id, code, name, party_kind, tax_id, contact_name, phone, email,
                       address, payment_terms_days, active, notes, created_at
                  from com_counterparties
                 where farm_id = ? and id = ?
                """, rows::mapCounterparty, farmId, id)
                .stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "counterparty not found"));
    }

    private ContractDto getContract(UUID farmId, UUID id) {
        return jdbc.queryForObject("""
                select c.id, c.farm_id, c.contract_code, c.direction, c.counterparty_id, cp.name as counterparty_name,
                       c.product_code, c.uom_code, c.unit_price_idr, c.min_qty, c.max_qty,
                       c.valid_from, c.valid_to, c.status, c.notes, c.created_at
                  from com_contracts c
                  join com_counterparties cp on cp.id = c.counterparty_id and cp.farm_id = c.farm_id
                 where c.farm_id = ? and c.id = ?
                """, rows::mapContract, farmId, id);
    }

    private QuoteDto getQuote(UUID farmId, UUID id) {
        return jdbc.queryForObject("""
                select q.id, q.farm_id, q.quote_code, q.direction, q.counterparty_id, cp.name as counterparty_name,
                       q.contract_id, q.product_code, q.quantity, q.uom_code, q.unit_price_idr, q.total_amount_idr,
                       q.valid_until, q.status, q.notes, q.created_at
                  from com_quotes q
                  join com_counterparties cp on cp.id = q.counterparty_id and cp.farm_id = q.farm_id
                 where q.farm_id = ? and q.id = ?
                """, rows::mapQuote, farmId, id);
    }
}
