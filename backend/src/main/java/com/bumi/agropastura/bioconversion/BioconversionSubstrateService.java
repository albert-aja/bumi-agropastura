package com.bumi.agropastura.bioconversion;

import com.bumi.agropastura.bioconversion.BioconversionSubstrateDtos.*;
import com.bumi.agropastura.inventory.InventoryService;
import com.bumi.agropastura.service.BadRequestException;
import com.bumi.agropastura.service.ModuleConfigService;
import com.bumi.agropastura.transfers.TransferService;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Array;
import java.sql.Date;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Service for Domain Follow-Up #4B: Phase 3 bioconversion_substrate operations.
 * Advisory and record-keeping only: zero actuator/mister/humidifier/fan/heater control.
 *
 * Circular feed bridge:
 *   - harvest_primary mints a trace_lots row; when invItemId is supplied, posts an inv_ledger
 *     receipt + inv_lot_trace_links.
 *   - harvest_byproduct (frass / spent_substrate) mints a separate trace_lots row (and optional
 *     inv_ledger receipt) without altering primary harvest totals or unit cost.
 *   - Harvest quantities are kilograms, so the receiving stock item must be counted in kg.
 *   - Either harvest received into a feed item gets a QA_HOLD in inv_lot_hold_events in the same
 *     transaction, so FEFO / FeedingService / FeedMill cannot draw it until released.
 */
@Service
@RequiredArgsConstructor
public class BioconversionSubstrateService {

    private final JdbcTemplate jdbc;
    private final InventoryService inventory;
    private final ModuleConfigService modules;

    public List<SubstrateProfileDto> listProfiles(UUID orgId) {
        return jdbc.query("""
                select p.id, p.organization_id, p.code, p.name, p.category, p.created_at,
                       v.id as version_id, v.version_no, v.tracking_unit, v.harvest_mode,
                       v.primary_output_type, v.byproduct_output_types, v.cycle_days_est,
                       v.target_temp_min_c, v.target_temp_max_c,
                       v.target_rh_min_pct, v.target_rh_max_pct,
                       v.target_co2_max_ppm,
                       v.target_substrate_moisture_min_pct, v.target_substrate_moisture_max_pct,
                       v.notes
                  from bioconversion_profiles p
                  left join lateral (
                      select *
                        from bioconversion_profile_versions pv
                       where pv.profile_id = p.id
                       order by pv.version_no desc
                       limit 1
                  ) v on true
                 where p.organization_id is null or p.organization_id = ?
                 order by p.code, (case when p.organization_id is not null then 0 else 1 end)
                """, (rs, i) -> {
            UUID rowOrg = rs.getObject("organization_id", UUID.class);
            String notes = rs.getString("notes");
            boolean placeholder = notes != null && notes.toLowerCase(Locale.ROOT).matches(".*(placeholder|pending).*");
            return new SubstrateProfileDto(
                    rs.getObject("id", UUID.class),
                    rowOrg,
                    rowOrg == null ? "global" : "org",
                    rs.getString("code"),
                    rs.getString("name"),
                    rs.getString("category"),
                    rs.getObject("version_id", UUID.class),
                    (Integer) rs.getObject("version_no"),
                    rs.getString("tracking_unit"),
                    rs.getString("harvest_mode"),
                    rs.getString("primary_output_type"),
                    toStringList(rs.getArray("byproduct_output_types")),
                    (Integer) rs.getObject("cycle_days_est"),
                    rs.getBigDecimal("target_temp_min_c"),
                    rs.getBigDecimal("target_temp_max_c"),
                    rs.getBigDecimal("target_rh_min_pct"),
                    rs.getBigDecimal("target_rh_max_pct"),
                    rs.getBigDecimal("target_co2_max_ppm"),
                    rs.getBigDecimal("target_substrate_moisture_min_pct"),
                    rs.getBigDecimal("target_substrate_moisture_max_pct"),
                    notes,
                    placeholder,
                    toOffsetDateTime(rs.getTimestamp("created_at"))
            );
        }, orgId);
    }

    public List<SubstrateUnitDto> listUnits(UUID farmId) {
        return jdbc.query("""
                select id, farm_id, code, name, unit_type, capacity_units, active, created_at
                  from substrate_units
                 where farm_id = ?
                 order by code
                """, (rs, i) -> new SubstrateUnitDto(
                rs.getObject("id", UUID.class),
                rs.getObject("farm_id", UUID.class),
                rs.getString("code"),
                rs.getString("name"),
                rs.getString("unit_type"),
                (Integer) rs.getObject("capacity_units"),
                rs.getBoolean("active"),
                toOffsetDateTime(rs.getTimestamp("created_at"))
        ), farmId);
    }

    @Transactional
    public SubstrateUnitDto createUnit(UUID farmId, CreateSubstrateUnitRequest req) {
        String code = req.code().trim().toUpperCase(Locale.ROOT);
        try {
            return jdbc.queryForObject("""
                    insert into substrate_units (farm_id, code, name, unit_type, capacity_units, active)
                    values (?, ?, ?, ?, ?, true)
                    returning id, farm_id, code, name, unit_type, capacity_units, active, created_at
                    """, (rs, i) -> new SubstrateUnitDto(
                    rs.getObject("id", UUID.class),
                    rs.getObject("farm_id", UUID.class),
                    rs.getString("code"),
                    rs.getString("name"),
                    rs.getString("unit_type"),
                    (Integer) rs.getObject("capacity_units"),
                    rs.getBoolean("active"),
                    toOffsetDateTime(rs.getTimestamp("created_at"))
            ), farmId, code, req.name().trim(), req.unitType(), req.capacityUnits());
        } catch (DuplicateKeyException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Substrate unit code already exists on this farm");
        }
    }

    public List<BioconversionBatchDto> listBatches(UUID farmId, String status) {
        StringBuilder sql = new StringBuilder("""
                select b.id, b.farm_id, b.substrate_unit_id, u.code as unit_code, u.name as unit_name,
                       b.profile_version_id, p.code as profile_code, p.name as profile_name, p.category,
                       v.tracking_unit, v.harvest_mode, v.primary_output_type, v.byproduct_output_types,
                       b.batch_code, b.started_on, b.status, b.substrate_input_kg,
                       b.substrate_source_notes, b.unit_count, b.notes, b.created_at,
                       coalesce(ev.feed_kg, 0) as feed_kg,
                       coalesce(ev.primary_kg, 0) as primary_kg,
                       coalesce(ev.byproduct_kg, 0) as byproduct_kg,
                       (b.substrate_input_kg is not null or ev.feed_count > 0) as has_substrate_input
                  from bioconversion_batches b
                  join substrate_units u on u.id = b.substrate_unit_id
                  join bioconversion_profile_versions v on v.id = b.profile_version_id
                  join bioconversion_profiles p on p.id = v.profile_id
                  left join lateral (
                      select sum(case when e.event_type = 'substrate_feed' then coalesce(e.quantity_kg, 0) else 0 end) as feed_kg,
                             count(*) filter (where e.event_type = 'substrate_feed' and e.quantity_kg is not null) as feed_count,
                             sum(case when e.event_type = 'harvest_primary' then coalesce(e.quantity_kg, 0) else 0 end) as primary_kg,
                             sum(case when e.event_type = 'harvest_byproduct' then coalesce(e.quantity_kg, 0) else 0 end) as byproduct_kg
                        from bioconversion_events e
                       where e.batch_id = b.id
                  ) ev on true
                 where b.farm_id = ?
                """);
        List<Object> params = new ArrayList<>();
        params.add(farmId);
        if (status != null && !status.isBlank()) {
            sql.append(" and b.status = ? ");
            params.add(status.trim());
        }
        sql.append(" order by b.started_on desc, b.created_at desc ");
        return jdbc.query(sql.toString(), (rs, i) -> {
            BigDecimal baseInput = rs.getBigDecimal("substrate_input_kg");
            BigDecimal feedKg = rs.getBigDecimal("feed_kg");
            boolean hasInput = rs.getBoolean("has_substrate_input");
            BigDecimal totalInput = hasInput
                    ? (baseInput == null ? BigDecimal.ZERO : baseInput).add(feedKg == null ? BigDecimal.ZERO : feedKg)
                    : null;
            BigDecimal primaryKg = rs.getBigDecimal("primary_kg");
            BigDecimal byproductKg = rs.getBigDecimal("byproduct_kg");
            BigDecimal ratio = computeConversionRatio(primaryKg, totalInput);
            return new BioconversionBatchDto(
                    rs.getObject("id", UUID.class),
                    rs.getObject("farm_id", UUID.class),
                    rs.getObject("substrate_unit_id", UUID.class),
                    rs.getString("unit_code"),
                    rs.getString("unit_name"),
                    rs.getObject("profile_version_id", UUID.class),
                    rs.getString("profile_code"),
                    rs.getString("profile_name"),
                    rs.getString("category"),
                    rs.getString("tracking_unit"),
                    rs.getString("harvest_mode"),
                    rs.getString("primary_output_type"),
                    toStringList(rs.getArray("byproduct_output_types")),
                    rs.getString("batch_code"),
                    rs.getDate("started_on").toLocalDate(),
                    rs.getString("status"),
                    baseInput,
                    totalInput,
                    primaryKg,
                    byproductKg,
                    ratio,
                    rs.getString("substrate_source_notes"),
                    (Integer) rs.getObject("unit_count"),
                    rs.getString("notes"),
                    toOffsetDateTime(rs.getTimestamp("created_at"))
            );
        }, params.toArray());
    }

    @Transactional
    public BioconversionBatchDto createBatch(UUID farmId, UUID orgId, UUID userId, CreateBioconversionBatchRequest req) {
        Integer unitOk = jdbc.queryForObject(
                "select count(*) from substrate_units where id = ? and farm_id = ? and active = true",
                Integer.class, req.substrateUnitId(), farmId);
        if (unitOk == null || unitOk == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Substrate unit not found on this farm");
        }
        Integer verOk = jdbc.queryForObject("""
                select count(*)
                  from bioconversion_profile_versions v
                  join bioconversion_profiles p on p.id = v.profile_id
                 where v.id = ? and (p.organization_id is null or p.organization_id = ?)
                """, Integer.class, req.profileVersionId(), orgId);
        if (verOk == null || verOk == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Bioconversion profile version not found");
        }
        String code = req.batchCode().trim().toUpperCase(Locale.ROOT);
        UUID id;
        try {
            id = jdbc.queryForObject("""
                    insert into bioconversion_batches (
                        farm_id, substrate_unit_id, profile_version_id, batch_code,
                        started_on, status, substrate_input_kg, substrate_source_notes,
                        unit_count, notes, created_by
                    ) values (?, ?, ?, ?, ?, 'active', ?, ?, ?, ?, ?)
                    returning id
                    """, UUID.class,
                    farmId, req.substrateUnitId(), req.profileVersionId(), code,
                    Date.valueOf(req.startedOn()), req.substrateInputKg(),
                    trimOrNull(req.substrateSourceNotes()), req.unitCount(),
                    trimOrNull(req.notes()), userId);
        } catch (DuplicateKeyException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Batch code already exists on this farm");
        }
        return listBatches(farmId, null).stream()
                .filter(b -> b.id().equals(id))
                .findFirst()
                .orElseThrow();
    }

    public List<BioconversionEventDto> listEvents(UUID farmId, UUID batchId) {
        ensureBatch(farmId, batchId, false);
        return jdbc.query("""
                select e.id, e.farm_id, e.batch_id, e.event_type, e.occurred_on,
                       e.quantity_kg, e.output_type, e.trace_lot_id, tl.lot_code as trace_lot_code,
                       e.inv_item_id,
                       (select l.id from inv_lot_trace_links t join inv_lots l on l.id = t.inv_lot_id
                         where t.trace_lot_id = e.trace_lot_id limit 1) as inv_lot_id,
                       exists (
                           select 1 from inv_lot_hold_events h
                            where h.reference_type = 'bioconversion_event'
                              and h.reference_id = e.id
                              and h.action = 'hold'
                       ) as qa_hold_applied,
                       e.notes, e.recorded_by, e.created_at,
                       s.status as stock_status, s.requested_kg, s.issued_kg, s.held_stock_present
                  from bioconversion_events e
                  left join trace_lots tl on tl.id = e.trace_lot_id
                  left join bioconversion_feed_stock_entries s on s.event_id = e.id
                 where e.farm_id = ? and e.batch_id = ?
                 order by e.occurred_on desc, e.created_at desc
                """, (rs, i) -> new BioconversionEventDto(
                rs.getObject("id", UUID.class),
                rs.getObject("farm_id", UUID.class),
                rs.getObject("batch_id", UUID.class),
                rs.getString("event_type"),
                rs.getDate("occurred_on").toLocalDate(),
                rs.getBigDecimal("quantity_kg"),
                rs.getString("output_type"),
                rs.getObject("trace_lot_id", UUID.class),
                rs.getString("trace_lot_code"),
                rs.getObject("inv_item_id", UUID.class),
                rs.getObject("inv_lot_id", UUID.class),
                rs.getBoolean("qa_hold_applied"),
                rs.getString("notes"),
                rs.getObject("recorded_by", UUID.class),
                toOffsetDateTime(rs.getTimestamp("created_at")),
                rs.getString("stock_status"),
                rs.getBigDecimal("requested_kg"),
                rs.getBigDecimal("issued_kg"),
                rs.getObject("held_stock_present", Boolean.class)
        ), farmId, batchId);
    }

    @Transactional
    public BioconversionEventDto recordEvent(UUID farmId, UUID orgId, UUID userId, UUID batchId,
                                             RecordBioconversionEventRequest req) {
        // the row lock makes a harvest and a close of the same batch take turns
        BatchMeta batch = ensureBatch(farmId, batchId, true);
        if (!"active".equals(batch.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Cannot record events on a closed batch");
        }
        LocalDate today = farmToday(farmId);
        if (req.occurredOn().isBefore(batch.startedOn()) || req.occurredOn().isAfter(today)) {
            throw new BadRequestException("BIOCONVERSION_DATE_OUT_OF_RANGE",
                    "occurredOn must be between the batch start date " + batch.startedOn() + " and today " + today);
        }
        String type = req.eventType();
        String outputType = trimOrNull(req.outputType());
        if ("harvest_primary".equals(type) || "harvest_byproduct".equals(type)) {
            if (req.quantityKg() == null || req.quantityKg().compareTo(BigDecimal.ZERO) <= 0) {
                throw new IllegalArgumentException("quantityKg must be > 0 for harvest events");
            }
            if (outputType == null) {
                outputType = "harvest_primary".equals(type)
                        ? batch.primaryOutputType()
                        : (batch.byproductOutputTypes().isEmpty() ? "byproduct" : batch.byproductOutputTypes().get(0));
            }
        }

        boolean feed = "substrate_feed".equals(type);
        if (feed && req.invItemId() != null) {
            requireKgItem(orgId, req.invItemId());
            if (req.quantityKg() == null || req.quantityKg().signum() <= 0) {
                throw new IllegalArgumentException("quantityKg must be > 0 to draw a stock item");
            }
        }

        UUID eventId = UUID.randomUUID();
        UUID traceLotId = null;
        String traceLotCode = null;
        UUID invLotId = null;
        boolean qaHoldApplied = false;

        if ("harvest_primary".equals(type) || "harvest_byproduct".equals(type)) {
            ItemMeta item = req.invItemId() == null ? null : requireKgItem(orgId, req.invItemId());
            String kindTag = "harvest_primary".equals(type) ? "PRI" : "BYP";
            traceLotCode = "BC-" + batch.batchCode() + "-" + kindTag + "-" + eventId.toString().substring(0, 8).toUpperCase(Locale.ROOT);
            traceLotId = jdbc.queryForObject("""
                    insert into trace_lots (
                        organization_id, farm_id, lot_code, lot_kind,
                        origin_domain, origin_entity_id, quantity, uom_code,
                        status, metadata, created_by
                    ) values (?, ?, ?, 'bulk_processed', 'bioconversion', ?, ?, 'kg', 'active',
                              jsonb_build_object('batch_id', ?::text, 'event_type', ?::text, 'output_type', ?::text), ?)
                    returning id
                    """, UUID.class,
                    orgId, farmId, traceLotCode, eventId, req.quantityKg(),
                    batchId.toString(), type, outputType, userId);

            if (item != null) {
                UUID binId = resolveBin(farmId, req.invBinId());
                invLotId = jdbc.queryForObject("""
                        insert into inv_lots (organization_id, farm_id, item_id, lot_code, expires_on, created_by)
                        values (?, ?, ?, ?, ?, ?)
                        returning id
                        """, UUID.class,
                        orgId, farmId, item.id(), traceLotCode,
                        req.expiresOn() == null ? null : Date.valueOf(req.expiresOn()), userId);

                jdbc.update("""
                        insert into inv_ledger (
                            farm_id, item_id, lot_id, bin_id, movement_type, quantity,
                            reference_type, reference_id, reason, recorded_by
                        ) values (?, ?, ?, ?, 'receipt', ?, 'bioconversion_batch', ?, ?, ?)
                        """, farmId, item.id(), invLotId, binId, req.quantityKg(), batchId,
                        "Bioconversion " + type + " (" + outputType + ")", userId);

                jdbc.update("""
                        insert into inv_lot_trace_links (inv_lot_id, trace_lot_id, farm_id)
                        values (?, ?, ?)
                        """, invLotId, traceLotId, farmId);

                // Circular feed safety: any harvest received into a D6 feed item, primary or by-product,
                // enters QA_HOLD in the same transaction so FEFO / FeedingService / FeedMill block it
                // until a supervisor+ releases the hold.
                if ("feed".equals(item.category())) {
                    jdbc.update("""
                            insert into inv_lot_hold_events (
                                farm_id, lot_id, action, reason, reason_code, reference_type, reference_id, recorded_by
                            ) values (?, ?, 'hold', ?, 'QA_HOLD', 'bioconversion_event', ?, ?)
                            """, farmId, invLotId, TransferService.HOME_GROWN_HOLD_REASON, eventId, userId);
                    qaHoldApplied = true;
                }
            }
        }

        jdbc.update("""
                insert into bioconversion_events (
                    id, farm_id, batch_id, event_type, occurred_on,
                    quantity_kg, output_type, trace_lot_id, inv_item_id, notes, recorded_by
                ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, eventId, farmId, batchId, type, Date.valueOf(req.occurredOn()),
                req.quantityKg(), outputType, traceLotId, req.invItemId(),
                trimOrNull(req.notes()), userId);

        FeedStock stock = feed ? drawFeed(farmId, orgId, userId, batchId, eventId, req) : FeedStock.NONE;

        if ("close".equals(type)) {
            jdbc.update("update bioconversion_batches set status = 'harvested' where id = ? and farm_id = ?",
                    batchId, farmId);
        }

        OffsetDateTime createdAt = jdbc.queryForObject(
                "select created_at from bioconversion_events where id = ?",
                (rs, i) -> toOffsetDateTime(rs.getTimestamp("created_at")), eventId);

        return new BioconversionEventDto(
                eventId, farmId, batchId, type, req.occurredOn(),
                req.quantityKg(), outputType, traceLotId, traceLotCode,
                req.invItemId(), invLotId, qaHoldApplied,
                trimOrNull(req.notes()), userId, createdAt,
                stock.status(), stock.requestedKg(), stock.issuedKg(), stock.heldStockPresent()
        );
    }

    private record FeedStock(String status, BigDecimal requestedKg, BigDecimal issuedKg, Boolean heldStockPresent) {
        static final FeedStock NONE = new FeedStock(null, null, null, null);
    }

    /** Never fails on short stock: the feeding happened, so the entry says what the store could not give. */
    private FeedStock drawFeed(UUID farmId, UUID orgId, UUID userId, UUID batchId, UUID eventId,
                               RecordBioconversionEventRequest req) {
        UUID itemId = req.invItemId();
        BigDecimal requested = req.quantityKg() == null ? null : req.quantityKg().setScale(4, RoundingMode.HALF_UP);
        FeedStock out;
        List<UUID> ledgerIds = List.of();
        if (itemId == null) {
            out = new FeedStock("unlinked", requested, null, false);
        } else if (!modules.isEnabled(orgId, "inventory")) {
            out = new FeedStock("inventory_off", requested, null, false);
        } else {
            // a feeding entered late may only draw what the store could have given that day
            var issued = inventory.issueAsOf(farmId, orgId, userId, itemId, requested,
                    "bioconversion_batch", batchId, req.occurredOn());
            ledgerIds = issued.ledgerIds();
            boolean isShort = issued.issued().compareTo(requested) < 0;
            out = new FeedStock(isShort ? "short" : "posted", requested,
                    issued.issued().setScale(4, RoundingMode.HALF_UP),
                    isShort && inventory.hasBlockedStockAsOf(farmId, itemId, req.occurredOn()));
        }
        for (UUID ledgerId : ledgerIds) {
            jdbc.update("insert into bioconversion_feed_ledger_links (farm_id, event_id, inv_ledger_id)"
                    + " values (?, ?, ?)", farmId, eventId, ledgerId);
        }
        jdbc.update("""
                insert into bioconversion_feed_stock_entries (
                    farm_id, event_id, status, item_id, requested_kg, issued_kg, held_stock_present, recorded_by
                ) values (?, ?, ?, ?, ?, ?, ?, ?)
                """, farmId, eventId, out.status(), itemId, out.requestedKg(), out.issuedKg(),
                out.heldStockPresent(), userId);
        return out;
    }

    public List<SubstrateClimateReadingDto> listClimate(UUID farmId, UUID unitId) {
        ensureUnit(farmId, unitId);
        Targets targets = activeBatchTargets(farmId, unitId);
        return jdbc.query("""
                select id, farm_id, substrate_unit_id, measured_at,
                       temp_c, rh_pct, co2_ppm, substrate_moisture_pct, recorded_by, created_at
                  from substrate_climate_readings
                 where farm_id = ? and substrate_unit_id = ?
                 order by measured_at desc, created_at desc
                 limit 100
                """, (rs, i) -> {
            BigDecimal temp = rs.getBigDecimal("temp_c");
            BigDecimal rh = rs.getBigDecimal("rh_pct");
            BigDecimal co2 = rs.getBigDecimal("co2_ppm");
            BigDecimal moisture = rs.getBigDecimal("substrate_moisture_pct");
            return new SubstrateClimateReadingDto(
                    rs.getObject("id", UUID.class),
                    rs.getObject("farm_id", UUID.class),
                    rs.getObject("substrate_unit_id", UUID.class),
                    toOffsetDateTime(rs.getTimestamp("measured_at")),
                    temp, rh, co2, moisture,
                    evaluateAdvisoryFlags(temp, rh, co2, moisture, targets),
                    rs.getObject("recorded_by", UUID.class),
                    toOffsetDateTime(rs.getTimestamp("created_at"))
            );
        }, farmId, unitId);
    }

    @Transactional
    public SubstrateClimateReadingDto recordClimate(UUID farmId, UUID userId, UUID unitId,
                                                    RecordSubstrateClimateRequest req) {
        ensureUnit(farmId, unitId);
        if (req.tempC() == null && req.rhPct() == null && req.co2Ppm() == null && req.substrateMoisturePct() == null) {
            throw new IllegalArgumentException("At least one climate reading (tempC, rhPct, co2Ppm, or substrateMoisturePct) is required");
        }
        Targets targets = activeBatchTargets(farmId, unitId);
        UUID id = jdbc.queryForObject("""
                insert into substrate_climate_readings (
                    farm_id, substrate_unit_id, measured_at,
                    temp_c, rh_pct, co2_ppm, substrate_moisture_pct, recorded_by
                ) values (?, ?, ?, ?, ?, ?, ?, ?)
                returning id
                """, UUID.class,
                farmId, unitId, Timestamp.from(req.measuredAt().toInstant()),
                req.tempC(), req.rhPct(), req.co2Ppm(), req.substrateMoisturePct(), userId);

        OffsetDateTime createdAt = jdbc.queryForObject(
                "select created_at from substrate_climate_readings where id = ?",
                (rs, i) -> toOffsetDateTime(rs.getTimestamp("created_at")), id);

        return new SubstrateClimateReadingDto(
                id, farmId, unitId, req.measuredAt(),
                req.tempC(), req.rhPct(), req.co2Ppm(), req.substrateMoisturePct(),
                evaluateAdvisoryFlags(req.tempC(), req.rhPct(), req.co2Ppm(), req.substrateMoisturePct(), targets),
                userId, createdAt
        );
    }

    public static BigDecimal computeConversionRatio(BigDecimal primaryHarvestKg, BigDecimal totalSubstrateInputKg) {
        if (primaryHarvestKg == null || totalSubstrateInputKg == null
                || totalSubstrateInputKg.compareTo(BigDecimal.ZERO) <= 0) {
            return null;
        }
        return primaryHarvestKg.divide(totalSubstrateInputKg, 4, RoundingMode.HALF_UP);
    }

    public static List<String> evaluateAdvisoryFlags(BigDecimal tempC, BigDecimal rhPct,
                                                     BigDecimal co2Ppm, BigDecimal moisturePct,
                                                     Targets targets) {
        if (targets == null) return List.of();
        List<String> flags = new ArrayList<>();
        if (tempC != null && targets.tempMin() != null && tempC.compareTo(targets.tempMin()) < 0) {
            flags.add("TEMP_BELOW_TARGET");
        }
        if (tempC != null && targets.tempMax() != null && tempC.compareTo(targets.tempMax()) > 0) {
            flags.add("TEMP_ABOVE_TARGET");
        }
        if (rhPct != null && targets.rhMin() != null && rhPct.compareTo(targets.rhMin()) < 0) {
            flags.add("RH_BELOW_TARGET");
        }
        if (rhPct != null && targets.rhMax() != null && rhPct.compareTo(targets.rhMax()) > 0) {
            flags.add("RH_ABOVE_TARGET");
        }
        if (co2Ppm != null && targets.co2Max() != null && co2Ppm.compareTo(targets.co2Max()) > 0) {
            flags.add("CO2_ABOVE_TARGET");
        }
        if (moisturePct != null && targets.moistureMin() != null && moisturePct.compareTo(targets.moistureMin()) < 0) {
            flags.add("MOISTURE_BELOW_TARGET");
        }
        if (moisturePct != null && targets.moistureMax() != null && moisturePct.compareTo(targets.moistureMax()) > 0) {
            flags.add("MOISTURE_ABOVE_TARGET");
        }
        return flags;
    }

    public record Targets(
            BigDecimal tempMin, BigDecimal tempMax,
            BigDecimal rhMin, BigDecimal rhMax,
            BigDecimal co2Max,
            BigDecimal moistureMin, BigDecimal moistureMax
    ) {}

    private record BatchMeta(
            UUID id, String batchCode, String status, LocalDate startedOn,
            String primaryOutputType, List<String> byproductOutputTypes
    ) {}

    private record ItemMeta(UUID id, String category, String uomCode) {}

    private Targets activeBatchTargets(UUID farmId, UUID unitId) {
        return jdbc.query("""
                select v.target_temp_min_c, v.target_temp_max_c,
                       v.target_rh_min_pct, v.target_rh_max_pct,
                       v.target_co2_max_ppm,
                       v.target_substrate_moisture_min_pct, v.target_substrate_moisture_max_pct
                  from bioconversion_batches b
                  join bioconversion_profile_versions v on v.id = b.profile_version_id
                 where b.farm_id = ? and b.substrate_unit_id = ? and b.status = 'active'
                 order by b.started_on desc, b.created_at desc
                 limit 1
                """, (rs, i) -> new Targets(
                rs.getBigDecimal("target_temp_min_c"),
                rs.getBigDecimal("target_temp_max_c"),
                rs.getBigDecimal("target_rh_min_pct"),
                rs.getBigDecimal("target_rh_max_pct"),
                rs.getBigDecimal("target_co2_max_ppm"),
                rs.getBigDecimal("target_substrate_moisture_min_pct"),
                rs.getBigDecimal("target_substrate_moisture_max_pct")
        ), farmId, unitId).stream().findFirst().orElse(null);
    }

    private void ensureUnit(UUID farmId, UUID unitId) {
        Integer ok = jdbc.queryForObject(
                "select count(*) from substrate_units where id = ? and farm_id = ?",
                Integer.class, unitId, farmId);
        if (ok == null || ok == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Substrate unit not found on this farm");
        }
    }

    /** With {@code lock}, holds the batch row until the caller's transaction ends. */
    private BatchMeta ensureBatch(UUID farmId, UUID batchId, boolean lock) {
        return jdbc.query("""
                select b.id, b.batch_code, b.status, b.started_on, v.primary_output_type, v.byproduct_output_types
                  from bioconversion_batches b
                  join bioconversion_profile_versions v on v.id = b.profile_version_id
                 where b.id = ? and b.farm_id = ?
                """ + (lock ? " for update of b" : ""), (rs, i) -> new BatchMeta(
                rs.getObject("id", UUID.class),
                rs.getString("batch_code"),
                rs.getString("status"),
                rs.getDate("started_on").toLocalDate(),
                rs.getString("primary_output_type"),
                toStringList(rs.getArray("byproduct_output_types"))
        ), batchId, farmId).stream().findFirst().orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Bioconversion batch not found on this farm"));
    }

    private LocalDate farmToday(UUID farmId) {
        String zone = jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId);
        return LocalDate.now(ZoneId.of(zone));
    }

    /** Refused before anything is written: the harvest quantity goes into the ledger as it is, in kg. */
    private ItemMeta requireKgItem(UUID orgId, UUID itemId) {
        ItemMeta item = jdbc.query("""
                select id, category, uom_code from inv_items where id = ? and organization_id = ?
                """, (rs, i) -> new ItemMeta(rs.getObject("id", UUID.class), rs.getString("category"),
                rs.getString("uom_code")), itemId, orgId).stream().findFirst().orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Inventory item not found in organization"));
        if (!"kg".equals(item.uomCode())) {
            throw new BadRequestException("BIOCONVERSION_ITEM_UNIT_NOT_KG",
                    "Quantity is recorded in kg; the inventory item is counted in " + item.uomCode());
        }
        return item;
    }

    private UUID resolveBin(UUID farmId, UUID requestedBinId) {
        if (requestedBinId != null) {
            Integer ok = jdbc.queryForObject(
                    "select count(*) from inv_bins where id = ? and farm_id = ?",
                    Integer.class, requestedBinId, farmId);
            if (ok == null || ok == 0) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Inventory bin not found on this farm");
            }
            return requestedBinId;
        }
        return jdbc.query(
                "select id from inv_bins where farm_id = ? order by created_at asc limit 1",
                (rs, i) -> rs.getObject("id", UUID.class), farmId
        ).stream().findFirst().orElseThrow(() ->
                new ResponseStatusException(HttpStatus.BAD_REQUEST, "No inventory bin configured on this farm"));
    }

    private static List<String> toStringList(Array arr) throws SQLException {
        if (arr == null) return List.of();
        Object raw = arr.getArray();
        if (raw instanceof String[] s) return List.of(s);
        return List.of();
    }

    private static OffsetDateTime toOffsetDateTime(Timestamp ts) {
        return ts == null ? null : ts.toInstant().atOffset(ZoneOffset.UTC);
    }

    private static String trimOrNull(String s) {
        if (s == null) return null;
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }
}
