package com.bumi.agropastura.aquaculture;

import com.bumi.agropastura.aquaculture.AquacultureDtos.AquaCohortDto;
import com.bumi.agropastura.aquaculture.AquacultureDtos.PlannedHarvestRequest;
import com.bumi.agropastura.aquaculture.AquacultureDtos.AquaCohortRequest;
import com.bumi.agropastura.aquaculture.AquacultureDtos.AquaHealthVisitDto;
import com.bumi.agropastura.aquaculture.AquacultureDtos.AquaHealthVisitRequest;
import com.bumi.agropastura.aquaculture.AquacultureDtos.CohortEventDto;
import com.bumi.agropastura.aquaculture.AquacultureDtos.CohortEventRequest;
import com.bumi.agropastura.aquaculture.AquacultureDtos.CohortStatusRequest;
import com.bumi.agropastura.aquaculture.AquacultureDtos.HarvestGrade;
import com.bumi.agropastura.aquaculture.AquacultureDtos.PondPrepLogDto;
import com.bumi.agropastura.aquaculture.AquacultureDtos.PondPrepLogRequest;
import com.bumi.agropastura.aquaculture.AquacultureDtos.WaterReadingDto;
import com.bumi.agropastura.aquaculture.AquacultureDtos.WaterReadingRequest;
import com.bumi.agropastura.aquaculture.AquacultureDtos.WaterUnitDto;
import com.bumi.agropastura.aquaculture.AquacultureDtos.WaterUnitRequest;
import com.bumi.agropastura.commerce.partnership.PartnershipService;
import com.bumi.agropastura.cycles.CycleType;
import com.bumi.agropastura.events.DomainEventPublisher;
import com.bumi.agropastura.lots.ProductionLotService;
import com.bumi.agropastura.service.ConflictException;
import com.bumi.agropastura.service.WorkOrderService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import com.bumi.agropastura.loss.LossDtos.LossType;
import com.bumi.agropastura.loss.LossReviewService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Water units, cohorts, water readings and the cohort event log. Records only: nothing is actuated. */
@Service
@RequiredArgsConstructor
public class AquacultureService {

    private static final Set<String> HARVESTS = Set.of("cutting_harvest", "full_harvest");
    private static final Map<String, Set<String>> TRANSITIONS = Map.of(
            "planned", Set.of("active", "cancelled"),
            "active", Set.of("quarantined", "harvested", "cancelled"),
            "quarantined", Set.of("active", "cancelled"),
            "harvested", Set.of(),
            "cancelled", Set.of());

    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final WaterLimitAlerts waterLimitAlerts;
    private final AquaFeedingService feedingService;
    private final ProductionLotService lotService;
    private final LossReviewService losses;
    private final DomainEventPublisher events;

    // ------------------------------------------------------------------ water units

    public List<WaterUnitDto> waterUnits(UUID farmId) {
        return jdbc.query("select w.*, cp.name as partner_name from water_units w"
                        + " left join com_counterparties cp on cp.id = w.partner_id and cp.farm_id = w.farm_id"
                        + " where w.farm_id = ? order by w.code",
                (rs, i) -> waterUnit(rs), farmId);
    }

    @Transactional
    public WaterUnitDto createWaterUnit(UUID farmId, WaterUnitRequest r) {
        String ownershipMode = PartnershipService.normalizeOwnershipMode(r.ownershipMode());
        PartnershipService.validateAssetOwnership(jdbc, farmId, ownershipMode, r.partnerId());
        UUID id = UUID.randomUUID();
        try {
            jdbc.update("insert into water_units (id, farm_id, code, name, unit_type, water_type, volume_m3,"
                            + " area_m2, depth_m, line_length_m, ownership_mode, partner_id)"
                            + " values (?,?,?,?,?,?,?,?,?,?,?,?)",
                    id, farmId, r.code().trim(), r.name().trim(), r.unitType(), r.waterType(), r.volumeM3(),
                    r.areaM2(), r.depthM(), r.lineLengthM(), ownershipMode, r.partnerId());
        } catch (DuplicateKeyException e) {
            throw new ConflictException("water unit code already used");
        }
        return jdbc.queryForObject("select w.*, cp.name as partner_name from water_units w"
                        + " left join com_counterparties cp on cp.id = w.partner_id and cp.farm_id = w.farm_id"
                        + " where w.id = ?",
                (rs, i) -> waterUnit(rs), id);
    }

    private static WaterUnitDto waterUnit(ResultSet rs) throws SQLException {
        return new WaterUnitDto(uuid(rs, "id"), rs.getString("code"), rs.getString("name"),
                rs.getString("unit_type"), rs.getString("water_type"), rs.getBigDecimal("volume_m3"),
                rs.getBigDecimal("area_m2"), rs.getBigDecimal("depth_m"), rs.getBigDecimal("line_length_m"),
                rs.getBoolean("is_active"), rs.getString("ownership_mode"), uuid(rs, "partner_id"),
                rs.getString("partner_name"));
    }

    // ------------------------------------------------------------------ cohorts

    private static final String COHORTS = "select c.*, u.code as unit_code, u.unit_type, u.volume_m3, u.area_m2,"
            + " u.line_length_m, p.code as profile_code, v.id as profile_version_id, v.version_no as profile_version_no,"
            + " p.commodity_group, p.uses_feed, v.stocking_unit,"
            + " v.max_stocking_density from aqua_cohorts c"
            + " join water_units u on u.id = c.water_unit_id"
            + " join aqua_profile_versions v on v.id = c.aqua_profile_version_id"
            + " join aqua_profiles p on p.id = v.aqua_profile_id where c.farm_id = ?";

    public List<AquaCohortDto> cohorts(UUID farmId) {
        LocalDate today = today(farmId);
        return jdbc.query(COHORTS + " order by c.start_date desc, c.code", (rs, i) -> cohort(rs, today), farmId);
    }

    AquaCohortDto cohortById(UUID farmId, UUID cohortId) {
        LocalDate today = today(farmId);
        return jdbc.queryForObject(COHORTS + " and c.id = ?", (rs, i) -> cohort(rs, today), farmId, cohortId);
    }

    @Transactional
    public AquaCohortDto createCohort(UUID farmId, AquaCohortRequest r, UUID user) {
        String mode = r.cultureMode() == null ? "monoculture" : r.cultureMode();
        String slot = r.subSlotKey() == null || r.subSlotKey().isBlank() ? "default" : r.subSlotKey().trim();
        String waterLayer = r.waterLayer() == null || r.waterLayer().isBlank() ? null : r.waterLayer().trim();
        if (mode.equals("monoculture") && !slot.equals("default")) {
            throw new IllegalArgumentException("a monoculture uses the 'default' slot");
        }
        if (waterLayer != null && !mode.equals("polyculture")) {
            throw new IllegalArgumentException("waterLayer requires polyculture mode");
        }
        if (r.endDate() != null && r.endDate().isBefore(r.startDate())) {
            throw new IllegalArgumentException("endDate is before startDate");
        }
        List<Boolean> unit = jdbc.queryForList(
                "select is_active from water_units where id = ? and farm_id = ? for update",
                Boolean.class, r.waterUnitId(), farmId);
        if (unit.isEmpty()) throw new AccessDeniedException("access denied");
        if (!unit.get(0)) throw new ConflictException("water unit is not in use");
        if (jdbc.queryForList("select 1 from aqua_profile_versions v join aqua_profiles p"
                + " on p.id = v.aqua_profile_id join farms f on f.id = ? where v.id = ?"
                + " and (p.organization_id is null or p.organization_id = f.organization_id)",
                farmId, r.profileVersionId()).isEmpty()) {
            throw new IllegalArgumentException("unknown profile version");
        }
        if (r.originLotId() != null && jdbc.queryForList("select 1 from trace_lots where id = ? and farm_id = ?",
                r.originLotId(), farmId).isEmpty()) {
            throw new IllegalArgumentException("unknown origin lot");
        }
        // a stocked cohort that has passed its planned end is still in the water
        if (!jdbc.queryForList("select 1 from aqua_cohorts where water_unit_id = ?"
                        + " and status in ('active', 'quarantined') and end_date <= ? and end_date < ?"
                        + " and (sub_slot_key = ? or culture_mode <> ?)",
                r.waterUnitId(), Date.valueOf(r.startDate()), Date.valueOf(today(farmId)), slot, mode).isEmpty()) {
            throw new ConflictException("an overdue cohort still occupies this unit; close it first");
        }
        UUID id = UUID.randomUUID();
        try {
            jdbc.update("insert into aqua_cohorts (id, farm_id, water_unit_id, aqua_profile_version_id, code,"
                            + " status, culture_mode, sub_slot_key, water_layer, start_date, end_date, initial_count,"
                            + " initial_biomass_kg, origin_lot_id, created_by) values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                    id, farmId, r.waterUnitId(), r.profileVersionId(), r.code().trim(),
                    r.status() == null ? "planned" : r.status(), mode, slot, waterLayer, Date.valueOf(r.startDate()),
                    r.endDate() == null ? null : Date.valueOf(r.endDate()), r.initialCount(),
                    r.initialBiomassKg(), r.originLotId(), user);
        } catch (DuplicateKeyException e) {
            throw new ConflictException("cohort code already used");
        } catch (DataIntegrityViolationException e) {
            String message = String.valueOf(e.getMostSpecificCause().getMessage());
            if (message.contains("aqua_cohorts_slot_no_overlap")) {
                throw new ConflictException("another cohort already holds this slot in that period");
            }
            if (message.contains("aqua_cohorts_mode_no_overlap")) {
                throw new ConflictException("monoculture and polyculture cannot share a unit in the same period");
            }
            throw e;
        }
        return cohortById(farmId, id);
    }

    @Transactional
    public AquaCohortDto changeStatus(UUID farmId, UUID cohortId, CohortStatusRequest r) {
        Cohort c = lockCohort(farmId, cohortId);
        if (!TRANSITIONS.get(c.status()).contains(r.status())) {
            throw new ConflictException("cannot go from " + c.status() + " to " + r.status());
        }
        boolean closing = r.status().equals("harvested") || r.status().equals("cancelled");
        if (!closing) {
            jdbc.update("update aqua_cohorts set status = ? where id = ?", r.status(), cohortId);
            waterLimitAlerts.check(farmId, cohortUnit(cohortId));
            return cohortById(farmId, cohortId);
        }
        LocalDate today = today(farmId);
        // a cohort cancelled before it starts closes on its start date
        LocalDate end = r.endDate() != null ? r.endDate() : today.isBefore(c.start()) ? c.start() : today;
        if (end.isBefore(c.start()) || (r.endDate() != null && end.isAfter(today))) {
            throw new IllegalArgumentException("endDate must be between the start date and today");
        }
        if (r.status().equals("harvested")) requireNoWithdrawal(cohortId, c.zone(), end);
        jdbc.update("update aqua_cohorts set status = ?, end_date = ? where id = ?",
                r.status(), Date.valueOf(end), cohortId);
        if (r.status().equals("harvested")) publishClosed(farmId, cohortId);
        waterLimitAlerts.check(farmId, cohortUnit(cohortId));
        return cohortById(farmId, cohortId);
    }

    /** The scorecard is built later from the outbox, so its failure never undoes the harvest. */
    private void publishClosed(UUID farmId, UUID cohortId) {
        events.publish(farmId, DomainEventPublisher.CYCLE_CLOSED, CycleType.AQUA_COHORT.dbValue(), cohortId,
                Map.of("type", CycleType.AQUA_COHORT.dbValue()));
    }

    @Transactional
    public AquaCohortDto setPlannedHarvest(UUID farmId, UUID cohortId, PlannedHarvestRequest r) {
        Cohort c = lockCohort(farmId, cohortId);
        LocalDate on = r.plannedHarvestOn();
        if (on != null && on.isBefore(c.start())) {
            throw new IllegalArgumentException("plannedHarvestOn is before the start date");
        }
        jdbc.update("update aqua_cohorts set planned_harvest_on = ? where id = ?",
                on == null ? null : Date.valueOf(on), cohortId);
        return cohortById(farmId, cohortId);
    }

    private static AquaCohortDto cohort(ResultSet rs, LocalDate today) throws SQLException {
        Long count = (Long) rs.getObject("initial_count");
        BigDecimal biomass = rs.getBigDecimal("initial_biomass_kg");
        BigDecimal limit = rs.getBigDecimal("max_stocking_density");
        String unit = rs.getString("stocking_unit");
        BigDecimal density = unit == null ? null : switch (unit) {
            case "head_per_m3" -> per(count == null ? null : BigDecimal.valueOf(count), rs.getBigDecimal("volume_m3"));
            case "kg_per_m3" -> per(biomass, rs.getBigDecimal("volume_m3"));
            case "head_per_m2" -> per(count == null ? null : BigDecimal.valueOf(count), rs.getBigDecimal("area_m2"));
            case "kg_per_m2" -> per(biomass, rs.getBigDecimal("area_m2"));
            default -> per(biomass, rs.getBigDecimal("line_length_m"));
        };
        String densityStatus = density == null || limit == null ? "unknown"
                : density.compareTo(limit) > 0 ? "exceeded" : "ok";
        LocalDate withdrawal = date(rs, "withdrawal_until_date");
        return new AquaCohortDto(uuid(rs, "id"), rs.getString("code"), uuid(rs, "water_unit_id"),
                rs.getString("unit_code"), rs.getString("unit_type"), rs.getString("profile_code"),
                uuid(rs, "profile_version_id"), rs.getInt("profile_version_no"),
                rs.getString("commodity_group"), rs.getBoolean("uses_feed"), rs.getString("status"),
                rs.getString("culture_mode"), rs.getString("sub_slot_key"), date(rs, "start_date"),
                date(rs, "end_date"), count, biomass, uuid(rs, "origin_lot_id"), withdrawal,
                withdrawal != null && today.isBefore(withdrawal), densityStatus, density, limit, unit,
                date(rs, "planned_harvest_on"), rs.getString("water_layer"));
    }

    private static BigDecimal per(BigDecimal amount, BigDecimal size) {
        return amount == null || size == null ? null : amount.divide(size, 3, RoundingMode.HALF_UP);
    }

    // ------------------------------------------------------------------ water quality

    public List<WaterReadingDto> readings(UUID farmId, UUID unitId) {
        requireUnit(farmId, unitId, false);
        return jdbc.query("select * from water_quality_readings where water_unit_id = ? and is_current"
                + " order by reading_at desc limit 200", (rs, i) -> reading(rs), unitId);
    }

    /** A second reading for the same unit and time is a correction: a new revision, the old one kept. */
    @Transactional
    public WaterReadingDto addReading(UUID farmId, UUID unitId, WaterReadingRequest r, UUID user) {
        requireUnit(farmId, unitId, true);
        boolean nothing = Stream.of(r.tempC(), r.doMgL(), r.ph(), r.salinityPsu(), r.nh3MgL(), r.tanMgL())
                .allMatch(Objects::isNull);
        if (!nothing && "missing".equals(r.quality())) {
            throw new IllegalArgumentException("quality 'missing' is only for a reading with no values");
        }
        String quality = nothing ? "missing" : r.quality() == null ? "measured" : r.quality();
        Timestamp at = WorkOrderService.deviceTime(r.readingAt());
        Integer last = jdbc.queryForObject("select max(revision) from water_quality_readings"
                + " where water_unit_id = ? and reading_at = ?", Integer.class, unitId, at);
        jdbc.update("update water_quality_readings set is_current = false"
                + " where water_unit_id = ? and reading_at = ? and is_current", unitId, at);
        UUID id = UUID.randomUUID();
        jdbc.update("insert into water_quality_readings (id, farm_id, water_unit_id, reading_at, temp_c, do_mg_l,"
                        + " ph, salinity_psu, nh3_mg_l, tan_mg_l, source, quality, revision, recorded_by)"
                        + " values (?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                id, farmId, unitId, at, r.tempC(), r.doMgL(), r.ph(), r.salinityPsu(), r.nh3MgL(), r.tanMgL(),
                r.source(), quality, last == null ? 1 : last + 1, user);
        waterLimitAlerts.check(farmId, unitId);
        return jdbc.queryForObject("select * from water_quality_readings where id = ?", (rs, i) -> reading(rs), id);
    }

    // ------------------------------------------------------------------ pond prep logs

    public List<PondPrepLogDto> pondPrepLogs(UUID farmId, UUID unitId) {
        requireUnit(farmId, unitId, false);
        return jdbc.query("select * from aqua_pond_prep_logs where farm_id = ? and water_unit_id = ?"
                        + " order by performed_at desc, created_at desc limit 200",
                (rs, i) -> pondPrepLog(rs), farmId, unitId);
    }

    @Transactional
    public PondPrepLogDto addPondPrepLog(UUID farmId, UUID unitId, PondPrepLogRequest r, UUID user) {
        requireUnit(farmId, unitId, true);
        if (r.previousCohortId() != null && r.previousCohortId().equals(r.nextCohortId())) {
            throw new IllegalArgumentException("previousCohortId and nextCohortId must differ");
        }
        requireOptionalCohortOnUnit(farmId, unitId, r.previousCohortId(), "previousCohortId");
        requireOptionalCohortOnUnit(farmId, unitId, r.nextCohortId(), "nextCohortId");
        Timestamp performedAt = WorkOrderService.deviceTime(r.performedAt());
        String uom = r.uom() == null || r.uom().isBlank() ? null : r.uom().trim();
        String notes = r.notes() == null || r.notes().isBlank() ? null : r.notes().trim();
        UUID id = UUID.randomUUID();
        jdbc.update("insert into aqua_pond_prep_logs (id, farm_id, water_unit_id, previous_cohort_id,"
                        + " next_cohort_id, activity_type, performed_at, quantity, uom, water_exchange_pct,"
                        + " notes, recorded_by) values (?,?,?,?,?,?,?,?,?,?,?,?)",
                id, farmId, unitId, r.previousCohortId(), r.nextCohortId(), r.activityType(), performedAt,
                r.quantity(), uom, r.waterExchangePct(), notes, user);
        return jdbc.queryForObject("select * from aqua_pond_prep_logs where id = ?", (rs, i) -> pondPrepLog(rs), id);
    }

    private void requireOptionalCohortOnUnit(UUID farmId, UUID unitId, UUID cohortId, String field) {
        if (cohortId == null) return;
        if (jdbc.queryForList("select 1 from aqua_cohorts where id = ? and farm_id = ? and water_unit_id = ?",
                cohortId, farmId, unitId).isEmpty()) {
            throw new IllegalArgumentException("unknown " + field + " for water unit");
        }
    }

    private static PondPrepLogDto pondPrepLog(ResultSet rs) throws SQLException {
        return new PondPrepLogDto(uuid(rs, "id"), uuid(rs, "water_unit_id"),
                uuid(rs, "previous_cohort_id"), uuid(rs, "next_cohort_id"),
                rs.getString("activity_type"), time(rs, "performed_at"),
                rs.getBigDecimal("quantity"), rs.getString("uom"),
                rs.getBigDecimal("water_exchange_pct"), rs.getString("notes"),
                uuid(rs, "recorded_by"), time(rs, "created_at"));
    }

    // ------------------------------------------------------------------ health visits (non-diagnostic)

    public List<AquaHealthVisitDto> healthVisits(UUID farmId, UUID unitId) {
        requireUnit(farmId, unitId, false);
        return jdbc.query("select * from aqua_health_visits where farm_id = ? and water_unit_id = ?"
                        + " order by visited_at desc, created_at desc limit 200",
                (rs, i) -> healthVisit(rs), farmId, unitId);
    }

    @Transactional
    public AquaHealthVisitDto addHealthVisit(UUID farmId, UUID unitId, AquaHealthVisitRequest r, UUID user) {
        requireUnit(farmId, unitId, true);
        requireOptionalCohortOnUnit(farmId, unitId, r.cohortId(), "cohortId");
        Timestamp visitedAt = WorkOrderService.deviceTime(r.visitedAt());
        String visitor = r.visitorName().trim();
        String observations = trimOrNull(r.observations());
        String nonDiagnosticNotes = trimOrNull(r.nonDiagnosticNotes());
        String recommendedActions = trimOrNull(r.recommendedActions());
        UUID id = UUID.randomUUID();
        jdbc.update("insert into aqua_health_visits (id, farm_id, water_unit_id, cohort_id, visited_at,"
                        + " visitor_name, visit_type, observations, non_diagnostic_notes, recommended_actions,"
                        + " treatment_withdrawal_days, recorded_by) values (?,?,?,?,?,?,?,?,?,?,?,?)",
                id, farmId, unitId, r.cohortId(), visitedAt, visitor, r.visitType(), observations,
                nonDiagnosticNotes, recommendedActions, r.treatmentWithdrawalDays(), user);
        if (r.cohortId() != null && r.treatmentWithdrawalDays() != null && r.treatmentWithdrawalDays() > 0) {
            ZoneId zone = lockCohort(farmId, r.cohortId()).zone();
            refreshWithdrawalUntil(r.cohortId(), zone);
            LocalDate visitedDay = visitedAt.toInstant().atZone(zone).toLocalDate();
            lotService.quarantineLotsForRetroactiveAquaTreatment(farmId, r.cohortId(), visitedDay, r.treatmentWithdrawalDays());
        }
        return jdbc.queryForObject("select * from aqua_health_visits where id = ?",
                (rs, i) -> healthVisit(rs), id);
    }

    private static String trimOrNull(String v) {
        return v == null || v.isBlank() ? null : v.trim();
    }

    private static AquaHealthVisitDto healthVisit(ResultSet rs) throws SQLException {
        return new AquaHealthVisitDto(
                uuid(rs, "id"),
                uuid(rs, "water_unit_id"),
                uuid(rs, "cohort_id"),
                time(rs, "visited_at"),
                rs.getString("visitor_name"),
                rs.getString("visit_type"),
                rs.getString("observations"),
                rs.getString("non_diagnostic_notes"),
                rs.getString("recommended_actions"),
                (Integer) rs.getObject("treatment_withdrawal_days"),
                uuid(rs, "recorded_by"),
                time(rs, "created_at"));
    }

    private void refreshWithdrawalUntil(UUID cohortId, ZoneId zone) {
        jdbc.update("update aqua_cohorts set withdrawal_until_date = ("
                        + "  select max(d) from ("
                        + "    select (e.event_at at time zone ?)::date + e.withdrawal_days as d"
                        + "      from aqua_cohort_events e"
                        + "     where e.cohort_id = ? and e.event_type = 'treatment'"
                        + "       and e.withdrawal_days > 0"
                        + "       and not exists (select 1 from aqua_cohort_events n where n.corrects_event_id = e.id)"
                        + "    union all"
                        + "    select (v.visited_at at time zone ?)::date + v.treatment_withdrawal_days as d"
                        + "      from aqua_health_visits v"
                        + "     where v.cohort_id = ? and v.treatment_withdrawal_days > 0"
                        + "  ) holds"
                        + ") where id = ?",
                zone.getId(), cohortId, zone.getId(), cohortId, cohortId);
    }

    private void requireUnit(UUID farmId, UUID unitId, boolean lock) {
        if (jdbc.queryForList("select 1 from water_units where id = ? and farm_id = ?" + (lock ? " for update" : ""),
                unitId, farmId).isEmpty()) {
            throw new AccessDeniedException("access denied");
        }
    }

    private static WaterReadingDto reading(ResultSet rs) throws SQLException {
        BigDecimal tempC = rs.getBigDecimal("temp_c");
        BigDecimal ph = rs.getBigDecimal("ph");
        BigDecimal tan = rs.getBigDecimal("tan_mg_l");
        var em = com.bumi.agropastura.engine.modules.aqua.AquaWaterQualityModule.emerson(tan, tempC, ph);
        return new WaterReadingDto(uuid(rs, "id"), uuid(rs, "water_unit_id"), time(rs, "reading_at"),
                tempC, rs.getBigDecimal("do_mg_l"), ph, rs.getBigDecimal("salinity_psu"),
                rs.getBigDecimal("nh3_mg_l"), tan, em == null ? null : em.nh3NMgL(),
                com.bumi.agropastura.engine.modules.aqua.AquaWaterQualityModule.UNIT_NH3_N,
                com.bumi.agropastura.engine.modules.aqua.AquaWaterQualityModule.UNIT_TAN,
                rs.getString("source"),
                rs.getString("quality"), rs.getInt("revision"));
    }

    // ------------------------------------------------------------------ cohort events

    private static final String EVENTS = "select e.*, exists (select 1 from aqua_cohort_events n"
            + " where n.corrects_event_id = e.id) as superseded,"
            + " s.status as stock_status, s.requested_kg, s.issued_kg,"
            + " l.id as lot_id, l.lot_code, l.status as lot_status,"
            + " (select coalesce(d.decision, 'pending') from loss_reviews r"
            + " left join loss_decisions d on d.review_id = r.id"
            + " where r.farm_id = e.farm_id and r.loss_type = 'pond_mortality' and r.record_id = e.id) as loss_status"
            + " from aqua_cohort_events e"
            + " left join current_aqua_feeding_stock s on s.event_id = e.id"
            + " left join trace_lots l on l.farm_id = e.farm_id"
            + "   and l.origin_domain = 'aquaculture_output' and l.origin_entity_id = e.id";

    public List<CohortEventDto> events(UUID farmId, UUID cohortId) {
        if (jdbc.queryForList("select 1 from aqua_cohorts where id = ? and farm_id = ?", cohortId, farmId)
                .isEmpty()) {
            throw new AccessDeniedException("access denied");
        }
        // a voided row only cancels a rejected death; the death itself shows as superseded
        List<CohortEventDto> rows = jdbc.query(
                EVENTS + " where e.cohort_id = ? and not e.voided order by e.event_at desc, e.created_at desc limit 500",
                (rs, i) -> event(rs, List.of()), cohortId);
        if (rows.isEmpty()) return rows;
        Map<UUID, List<HarvestGrade>> gradesByEvent = loadGrades(cohortId);
        return rows.stream().map(e -> withGrades(e, gradesByEvent.getOrDefault(e.id(), List.of()))).toList();
    }

    @Transactional
    public CohortEventDto record(UUID farmId, UUID cohortId, CohortEventRequest r, UUID user) {
        Cohort c = lockCohort(farmId, cohortId);
        String type = r.eventType();
        if (r.id() != null) {
            // checked after the lock, so a concurrent retry is seen, and before the rules a retry would now fail
            List<Boolean> existing = jdbc.queryForList("select cohort_id = ? and event_type = ? and recorded_by = ?"
                    + " from aqua_cohort_events where id = ?", Boolean.class, cohortId, type, user, r.id());
            if (!existing.isEmpty()) {
                if (existing.get(0)) return storedEvent(r.id());
                throw new ConflictException("event id already used");
            }
        }
        requireFields(r);
        if (type.equals("feeding") && !c.usesFeed()) {
            throw new IllegalArgumentException("this commodity is not fed");
        }
        if (r.itemId() != null && !type.equals("feeding")) {
            throw new IllegalArgumentException("itemId is only for feeding");
        }
        if (type.equals("drying_yield") && !c.group().equals("macroalgae")) {
            throw new IllegalArgumentException("drying yield is only for seaweed");
        }
        if (type.equals("feeding") && r.itemId() != null) {
            feedingService.validateFeedItem(c.orgId(), r.itemId());
        }
        validateGrades(r);
        boolean correction = r.correctsEventId() != null;
        if (correction) requireCorrectable(cohortId, r);
        else requireStatus(c.status(), type);

        Timestamp at = WorkOrderService.deviceTime(r.eventAt());
        LocalDate day = at.toInstant().atZone(c.zone()).toLocalDate();
        if (day.isBefore(c.start())) throw new IllegalArgumentException("event is before the cohort started");
        if (HARVESTS.contains(type)) requireNoWithdrawal(cohortId, c.zone(), day);

        UUID id = r.id() != null ? r.id() : UUID.randomUUID();
        jdbc.update("insert into aqua_cohort_events (id, farm_id, cohort_id, event_at, event_type, count_qty,"
                        + " weight_kg, avg_weight_g, moisture_pct, withdrawal_days, reference_id, notes,"
                        + " corrects_event_id, recorded_by) values (?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                id, farmId, cohortId, at, type, r.countQty(), r.weightKg(), r.avgWeightG(), r.moisturePct(),
                r.withdrawalDays(), r.referenceId(), r.notes(), r.correctsEventId(), user);

        if (type.equals("feeding")) {
            feedingService.recordFeedingStock(farmId, c.orgId(), cohortId, id, r.itemId(), r.weightKg(),
                    day, r.correctsEventId(), user);
        }
        if (HARVESTS.contains(type)) {
            lotService.onAquacultureOutput(farmId, id, cohortId, r.weightKg(), r.countQty(), r.eventAt(),
                    r.correctsEventId(), user);
            if (r.grades() != null) {
                for (HarvestGrade g : r.grades()) {
                    jdbc.update("insert into aqua_harvest_grades (farm_id, event_id, size_class, weight_kg, count_qty)"
                                    + " values (?,?,?,?,?)",
                            farmId, id, g.sizeClass().trim(), g.weightKg(), g.countQty());
                }
            }
        }

        if (type.equals("stocking") && c.status().equals("planned")) {
            jdbc.update("update aqua_cohorts set status = 'active' where id = ?", cohortId);
            waterLimitAlerts.check(farmId, cohortUnit(cohortId));
        }
        // a full harvest closes the cohort; correcting it later does not reopen it
        if (type.equals("full_harvest") && !correction) {
            jdbc.update("update aqua_cohorts set status = 'harvested', end_date = ? where id = ?",
                    Date.valueOf(day), cohortId);
            publishClosed(farmId, cohortId);
            waterLimitAlerts.check(farmId, cohortUnit(cohortId));
        }
        if (type.equals("treatment")) {
            refreshWithdrawalUntil(cohortId, c.zone());
            lotService.quarantineLotsForRetroactiveAquaTreatment(farmId, cohortId, day, r.withdrawalDays());
        }
        if (type.equals("mortality")) {
            losses.onRecorded(farmId, LossType.POND_MORTALITY, id, cohortId, day,
                    r.countQty() == null ? null : BigDecimal.valueOf(r.countQty()), r.weightKg(), user);
        }
        return storedEvent(id);
    }

    private CohortEventDto storedEvent(UUID id) {
        List<HarvestGrade> grades = gradesForEvent(id);
        return jdbc.queryForObject(EVENTS + " where e.id = ?", (rs, i) -> event(rs, grades), id);
    }

    private static void validateGrades(CohortEventRequest r) {
        if (r.grades() == null || r.grades().isEmpty()) return;
        if (!HARVESTS.contains(r.eventType())) {
            throw new IllegalArgumentException("grades are only allowed on harvest events");
        }
        if (r.weightKg() == null) {
            throw new IllegalArgumentException("grades require a harvest weight");
        }
        BigDecimal total = BigDecimal.ZERO;
        Set<String> seen = new java.util.HashSet<>();
        for (HarvestGrade g : r.grades()) {
            String key = g.sizeClass() == null ? "" : g.sizeClass().trim();
            if (key.isEmpty() || key.length() > 40) {
                throw new IllegalArgumentException("sizeClass must be 1 to 40 characters");
            }
            if (!seen.add(key)) {
                throw new IllegalArgumentException("duplicate sizeClass: " + key);
            }
            if (g.weightKg() == null || g.weightKg().signum() <= 0) {
                throw new IllegalArgumentException("grade weightKg must be positive");
            }
            if (g.countQty() != null && g.countQty() <= 0) {
                throw new IllegalArgumentException("grade countQty must be positive");
            }
            total = total.add(g.weightKg());
        }
        if (total.compareTo(r.weightKg()) > 0) {
            throw new IllegalArgumentException("grade weights exceed the harvest weight");
        }
    }

    private Map<UUID, List<HarvestGrade>> loadGrades(UUID cohortId) {
        Map<UUID, List<HarvestGrade>> out = new java.util.HashMap<>();
        jdbc.query("select g.event_id, g.size_class, g.weight_kg, g.count_qty"
                        + " from aqua_harvest_grades g join aqua_cohort_events e on e.id = g.event_id"
                        + " where e.cohort_id = ? order by g.size_class",
                rs -> {
                    out.computeIfAbsent(uuid(rs, "event_id"), k -> new java.util.ArrayList<>())
                            .add(new HarvestGrade(rs.getString("size_class"), rs.getBigDecimal("weight_kg"),
                                    (Long) rs.getObject("count_qty")));
                },
                cohortId);
        return out;
    }

    private List<HarvestGrade> gradesForEvent(UUID eventId) {
        return jdbc.query("select size_class, weight_kg, count_qty from aqua_harvest_grades"
                        + " where event_id = ? order by size_class",
                (rs, i) -> new HarvestGrade(rs.getString("size_class"), rs.getBigDecimal("weight_kg"),
                        (Long) rs.getObject("count_qty")),
                eventId);
    }

    private static CohortEventDto withGrades(CohortEventDto e, List<HarvestGrade> grades) {
        return new CohortEventDto(e.id(), e.cohortId(), e.eventAt(), e.eventType(), e.countQty(), e.weightKg(),
                e.avgWeightG(), e.moisturePct(), e.withdrawalDays(), e.referenceId(), e.notes(),
                e.correctsEventId(), e.recordedBy(), e.superseded(), e.stockStatus(), e.requestedKg(),
                e.issuedKg(), e.lotId(), e.lotCode(), e.lotStatus(), grades, e.lossStatus());
    }

    private static void requireFields(CohortEventRequest r) {
        boolean quantity = r.countQty() != null || r.weightKg() != null;
        boolean ok = switch (r.eventType()) {
            case "stocking", "mortality", "cutting_harvest", "full_harvest" -> quantity;
            case "sampling" -> r.avgWeightG() != null;
            case "feeding" -> r.weightKg() != null;
            case "treatment" -> r.withdrawalDays() != null && r.notes() != null && !r.notes().isBlank();
            case "drying_yield" -> r.weightKg() != null && r.moisturePct() != null;
            default -> false;
        };
        if (!ok) throw new IllegalArgumentException("required fields are missing for " + r.eventType());
        if (r.withdrawalDays() != null && !r.eventType().equals("treatment")) {
            throw new IllegalArgumentException("withdrawalDays is only for a treatment");
        }
    }

    private void requireCorrectable(UUID cohortId, CohortEventRequest r) {
        List<Map<String, Object>> original = jdbc.queryForList(EVENTS + " where e.id = ? and e.cohort_id = ?",
                r.correctsEventId(), cohortId);
        if (original.isEmpty()) throw new IllegalArgumentException("unknown event to correct");
        if (!r.eventType().equals(original.get(0).get("event_type"))) {
            throw new IllegalArgumentException("a correction keeps the event type");
        }
        if (Boolean.TRUE.equals(original.get(0).get("voided"))) {
            throw new ConflictException("that death was rejected; record a new one");
        }
        if (Boolean.TRUE.equals(original.get(0).get("superseded"))) {
            throw new ConflictException("that event was already corrected");
        }
    }

    private static void requireStatus(String status, String type) {
        boolean allowed = switch (status) {
            case "planned" -> type.equals("stocking");
            case "active" -> true;
            // quarantined stock stays in the water
            case "quarantined" -> !HARVESTS.contains(type);
            case "harvested" -> type.equals("drying_yield");
            default -> false;
        };
        if (!allowed) throw new ConflictException(type + " is not allowed while the cohort is " + status);
    }

    /** A treatment or health visit on day D with N withdrawal days holds harvest from D up to, not including, D + N. */
    private void requireNoWithdrawal(UUID cohortId, ZoneId zone, LocalDate harvest) {
        LocalDate until = jdbc.query("select max(d) as until from ("
                        + "  select (e.event_at at time zone ?)::date + e.withdrawal_days as d"
                        + "    from aqua_cohort_events e where e.cohort_id = ? and e.event_type = 'treatment'"
                        + "     and e.withdrawal_days > 0"
                        + "     and (e.event_at at time zone ?)::date <= ?"
                        + "     and (e.event_at at time zone ?)::date + e.withdrawal_days > ?"
                        + "     and not exists (select 1 from aqua_cohort_events n where n.corrects_event_id = e.id)"
                        + "  union all"
                        + "  select (v.visited_at at time zone ?)::date + v.treatment_withdrawal_days as d"
                        + "    from aqua_health_visits v where v.cohort_id = ?"
                        + "     and v.treatment_withdrawal_days > 0"
                        + "     and (v.visited_at at time zone ?)::date <= ?"
                        + "     and (v.visited_at at time zone ?)::date + v.treatment_withdrawal_days > ?"
                        + ") holds",
                rs -> rs.next() ? date(rs, "until") : null,
                zone.getId(), cohortId, zone.getId(), Date.valueOf(harvest), zone.getId(), Date.valueOf(harvest),
                zone.getId(), cohortId, zone.getId(), Date.valueOf(harvest), zone.getId(), Date.valueOf(harvest));
        if (until != null) {
            throw new ConflictException("withdrawal period is active; harvest is possible from " + until);
        }
    }

    private static CohortEventDto event(ResultSet rs, List<HarvestGrade> grades) throws SQLException {
        return new CohortEventDto(uuid(rs, "id"), uuid(rs, "cohort_id"), time(rs, "event_at"),
                rs.getString("event_type"), (Long) rs.getObject("count_qty"), rs.getBigDecimal("weight_kg"),
                rs.getBigDecimal("avg_weight_g"), rs.getBigDecimal("moisture_pct"),
                (Integer) rs.getObject("withdrawal_days"), uuid(rs, "reference_id"), rs.getString("notes"),
                uuid(rs, "corrects_event_id"), uuid(rs, "recorded_by"), rs.getBoolean("superseded"),
                rs.getString("stock_status"), rs.getBigDecimal("requested_kg"), rs.getBigDecimal("issued_kg"),
                uuid(rs, "lot_id"), rs.getString("lot_code"), rs.getString("lot_status"), grades,
                rs.getString("loss_status"));
    }

    // ------------------------------------------------------------------ shared

    private record Cohort(UUID orgId, String status, LocalDate start, boolean usesFeed, String group, ZoneId zone) {}

    private Cohort lockCohort(UUID farmId, UUID cohortId) {
        List<Cohort> rows = jdbc.query("select f.organization_id, c.status, c.start_date, p.uses_feed,"
                        + " p.commodity_group, f.timezone"
                        + " from aqua_cohorts c join farms f on f.id = c.farm_id"
                        + " join aqua_profile_versions v on v.id = c.aqua_profile_version_id"
                        + " join aqua_profiles p on p.id = v.aqua_profile_id"
                        + " where c.id = ? and c.farm_id = ? for update of c",
                (rs, i) -> new Cohort(uuid(rs, "organization_id"), rs.getString("status"), date(rs, "start_date"),
                        rs.getBoolean("uses_feed"), rs.getString("commodity_group"),
                        ZoneId.of(rs.getString("timezone"))),
                cohortId, farmId);
        if (rows.isEmpty()) throw new AccessDeniedException("access denied");
        return rows.get(0);
    }

    private UUID cohortUnit(UUID cohortId) {
        return jdbc.queryForObject("select water_unit_id from aqua_cohorts where id = ?", UUID.class, cohortId);
    }

    private LocalDate today(UUID farmId) {
        String zone = jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId);
        return LocalDate.now(clock.withZone(ZoneId.of(zone)));
    }

    private static UUID uuid(ResultSet rs, String column) throws SQLException {
        return rs.getObject(column, UUID.class);
    }

    private static LocalDate date(ResultSet rs, String column) throws SQLException {
        Date d = rs.getDate(column);
        return d == null ? null : d.toLocalDate();
    }

    private static OffsetDateTime time(ResultSet rs, String column) throws SQLException {
        return rs.getTimestamp(column).toInstant().atOffset(ZoneOffset.UTC);
    }
}
