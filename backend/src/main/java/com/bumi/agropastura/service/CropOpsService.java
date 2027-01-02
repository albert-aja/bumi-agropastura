package com.bumi.agropastura.service;

import java.util.Map;
import com.bumi.agropastura.events.DomainEventPublisher;
import com.bumi.agropastura.fertilizer.AutomatedNpkFeedService;
import com.bumi.agropastura.dto.CoreOpsDtos.*;
import com.bumi.agropastura.harvest.HarvestJobs;
import com.bumi.agropastura.harvest.HarvestRecordService;
import com.bumi.agropastura.lots.LotDtos.HarvestWriteDto;
import com.bumi.agropastura.lots.ProductionLotService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.List;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.UUID;

/** Append-only crop observations and harvest reports. The device-made id makes retries no-ops. */
@Service
@RequiredArgsConstructor
public class CropOpsService {

    private final JdbcTemplate jdbc;
    private final HarvestRecordService records;
    private final HarvestJobs harvestJobs;
    private final DomainEventPublisher events;
    private final CropTreatmentService treatments;
    private final ProductionLotService lots;
    private final AutomatedNpkFeedService autoNpkFeeds;

    @Transactional
    public UUID observe(UUID farmId, ObservationRequest r, UUID user) {
        if (r.ecMsCm() == null && r.ph() == null && r.doMgL() == null && r.waterTempC() == null
                && blank(r.problem()) && blank(r.note())) {
            throw new IllegalArgumentException("record at least one measurement or note");
        }
        int inserted = jdbc.update("insert into crop_observations (id, farm_id, zone_id, ec_ms_cm, ph, do_mg_l,"
                        + " water_temp_c, problem, severity, note, observed_at, recorded_by)"
                        + " values (?,?,?,?,?,?,?,?,?,?,?,?) on conflict (id) do nothing",
                r.id(), farmId, r.zoneId(), r.ecMsCm(), r.ph(), r.doMgL(), r.waterTempC(), r.problem(), r.severity(),
                r.note(), WorkOrderService.deviceTime(r.observedAt()), user);
        if (inserted == 0) requireSameRecord("crop_observations", r.id(), farmId, user);
        return r.id();
    }

    @Transactional
    public UUID harvest(UUID farmId, HarvestRequest r, UUID user, boolean offlineSync) {
        return harvestWithLot(farmId, r, user, offlineSync).id();
    }

    @Transactional
    public HarvestWriteDto harvestWithLot(UUID farmId, HarvestRequest r, UUID user, boolean offlineSync) {
        Timestamp at = WorkOrderService.deviceTime(r.observedAt());
        records.lock(farmId);
        // a retry of a stored harvest must succeed, whatever was sprayed or recorded since
        if (records.isResend("harvest_reports", r.id(), farmId, user)) {
            return lots.existingForOrigin(farmId, ProductionLotService.ORIGIN_HARVEST, r.id());
        }
        boolean voided = records.requireCorrectable("harvest_reports", r.correctsId(), r.voided(), farmId);
        java.time.ZoneId tz = java.time.ZoneId.of(
                jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId));
        LocalDate harvestDate = LocalDate.ofInstant(at.toInstant(), tz);
        if (r.batchId() != null) {
            validateHarvestBatch(farmId, r.zoneId(), r.batchId(), harvestDate);
        }
        // cancelling a record is not a harvest, so a pre-harvest interval does not stop it
        List<CropTreatmentService.Hold> holds = voided
                ? List.of() : treatments.gate(farmId, r.zoneId(), at, offlineSync);
        jdbc.update("insert into harvest_reports (id, farm_id, zone_id, batch_id, quantity, uom, grade, note,"
                        + " observed_at, recorded_by, corrects_id, voided, rejected_quantity)"
                        + " values (?,?,?,?,?,?,?,?,?,?,?,?,?)",
                r.id(), farmId, r.zoneId(), r.batchId(), r.quantity(), r.uom(), r.grade(), r.note(), at, user,
                r.correctsId(), voided, r.rejectedQuantity());
        treatments.hold(farmId, r.zoneId(), r.id(), holds);
        HarvestWriteDto lotDto = lots.onHarvestReport(
                farmId, r.id(), r.zoneId(), harvestDate, r.quantity(), r.uom(),
                r.grade(), r.rejectedQuantity(), !holds.isEmpty(), r.correctsId(), voided, user, r.batchId());
        harvestJobs.harvestReport(farmId, r.zoneId(), at.toInstant());
        autoNpkFeeds.feedFromHarvestReport(farmId, r.id(), r.zoneId(), r.quantity(), r.uom(),
                harvestDate, r.correctsId(), voided, user);
        if (r.correctsId() == null) {
            events.publish(farmId, DomainEventPublisher.HARVEST_RECORDED, "harvest_report", r.id(),
                    Map.of("zoneId", r.zoneId(), "quantity", r.quantity(), "uom", r.uom(), "phiHold", !holds.isEmpty()));
        } else {
            jdbc.query("select zone_id, observed_at from harvest_reports where id = ?", rs -> {
                harvestJobs.harvestReport(farmId, rs.getObject("zone_id", UUID.class),
                        rs.getTimestamp("observed_at").toInstant());
            }, r.correctsId());
        }
        return lotDto;
    }

    public List<CropObservationDto> observations(UUID farmId) {
        return jdbc.query("select id, zone_id, ec_ms_cm, ph, do_mg_l, water_temp_c, problem, severity, note, observed_at"
                        + " from crop_observations where farm_id = ? order by observed_at desc limit 500",
                (rs, i) -> new CropObservationDto(rs.getObject("id", UUID.class),
                        rs.getObject("zone_id", UUID.class), rs.getBigDecimal("ec_ms_cm"), rs.getBigDecimal("ph"),
                        rs.getBigDecimal("do_mg_l"), rs.getBigDecimal("water_temp_c"), rs.getString("problem"),
                        rs.getString("severity"), rs.getString("note"), rs.getObject("observed_at",
                        java.time.OffsetDateTime.class)), farmId);
    }

    public List<HarvestReportDto> harvests(UUID farmId) {
        return harvestsPage(farmId, com.bumi.agropastura.dto.PageResponse.MAX_LIMIT, 0).items();
    }

    public com.bumi.agropastura.dto.PageResponse<HarvestReportDto> harvestsPage(UUID farmId, int limit, int offset) {
        int safeLimit = com.bumi.agropastura.dto.PageResponse.clampLimit(limit);
        int safeOffset = com.bumi.agropastura.dto.PageResponse.clampOffset(offset);
        Long totalObj = jdbc.queryForObject(
                "select count(*) from current_harvest_reports where farm_id = ?", Long.class, farmId);
        long total = totalObj == null ? 0L : totalObj;
        List<HarvestReportDto> items = jdbc.query("select id, zone_id, quantity, uom, grade, note, observed_at"
                        + " from current_harvest_reports where farm_id = ?"
                        + " order by observed_at desc, id desc limit ? offset ?",
                (rs, i) -> new HarvestReportDto(rs.getObject("id", UUID.class),
                        rs.getObject("zone_id", UUID.class), rs.getBigDecimal("quantity"), rs.getString("uom"),
                        rs.getString("grade"), rs.getString("note"), rs.getObject("observed_at",
                        java.time.OffsetDateTime.class)), farmId, safeLimit, safeOffset);
        return com.bumi.agropastura.dto.PageResponse.of(items, safeLimit, safeOffset, total);
    }

    public List<CropStageTimelineDto> stageTimelines(UUID farmId) {
        return stageTimelines(farmId, false);
    }

    /** The timelines of batches that are running now, without the planned ones. */
    public List<CropStageTimelineDto> activeStageTimelines(UUID farmId) {
        return stageTimelines(farmId, true);
    }

    private List<CropStageTimelineDto> stageTimelines(UUID farmId, boolean activeOnly) {
        Map<UUID, Map<String, Integer>> durations = new LinkedHashMap<>();
        jdbc.query("select crop_profile_version_id, stage, duration_days"
                        + " from farm_crop_stage_durations where farm_id = ?",
                rs -> {
                    durations.computeIfAbsent(rs.getObject("crop_profile_version_id", UUID.class),
                                    ignored -> new LinkedHashMap<>())
                            .put(rs.getString("stage"), rs.getInt("duration_days"));
                }, farmId);
        return jdbc.query("select z.id zone_id, z.code zone_code, z.name zone_name, b.crop_profile_version_id,"
                        + " cp.code crop_code, b.stage, b.start_date, b.stage_updated_on,"
                        + " case when jsonb_typeof(cpv.params->'lifecycle') = 'array'"
                        + " then array(select jsonb_array_elements_text(cpv.params->'lifecycle'))"
                        + " else array[]::text[] end lifecycle"
                        + " from batches b join zones z on z.id = b.zone_id and z.farm_id = b.farm_id"
                        + " join crop_profile_versions cpv on cpv.id = b.crop_profile_version_id"
                        + " join crop_profiles cp on cp.id = cpv.crop_profile_id"
                        + " where b.farm_id = ? and b.status in ("
                        + (activeOnly ? "'active'" : "'active', 'planned'") + ") and b.subarea_key = ''"
                        + " order by b.start_date, z.code",
                (rs, i) -> {
                    UUID profileId = rs.getObject("crop_profile_version_id", UUID.class);
                    java.sql.Array rawStages = rs.getArray("lifecycle");
                    List<String> stages = new ArrayList<>();
                    if (rawStages != null) {
                        Object[] values = (Object[]) rawStages.getArray();
                        for (Object value : values) stages.add(String.valueOf(value));
                    }
                    LocalDate start = rs.getObject("start_date", LocalDate.class);
                    LocalDate stageStart = rs.getObject("stage_updated_on", LocalDate.class);
                    Map<String, Integer> profileDurations = durations.getOrDefault(profileId, Map.of());
                    List<CropStageForecastDto> upcoming = new ArrayList<>();
                    int currentIndex = stages.indexOf(rs.getString("stage"));
                    LocalDate cursor = stageStart == null ? start : stageStart;
                    for (int index = currentIndex; index >= 0 && index < stages.size() - 1; index++) {
                        Integer days = profileDurations.get(stages.get(index));
                        if (days == null) break;
                        cursor = cursor.plusDays(days);
                        upcoming.add(new CropStageForecastDto(stages.get(index + 1), cursor));
                    }
                    return new CropStageTimelineDto(rs.getObject("zone_id", UUID.class),
                            rs.getString("zone_code"), rs.getString("zone_name"), profileId,
                            rs.getString("crop_code"), rs.getString("stage"), start, stageStart, stages,
                            Map.copyOf(profileDurations), List.copyOf(upcoming));
                }, farmId);
    }

    @Transactional
    public void setStageDuration(UUID farmId, UUID cropProfileVersionId, String stage, int durationDays, UUID user) {
        Integer valid = jdbc.queryForObject("select count(*) from batches b"
                        + " join crop_profile_versions cpv on cpv.id = b.crop_profile_version_id"
                        + " where b.farm_id = ? and b.crop_profile_version_id = ?"
                        + " and b.status in ('active', 'planned') and b.subarea_key = ''"
                        + " and (jsonb_exists(cpv.params->'stages', ?) or"
                        + " jsonb_exists(cpv.params->'lifecycle', ?))",
                Integer.class, farmId, cropProfileVersionId, stage, stage);
        if (valid == null || valid == 0) throw new IllegalArgumentException("stage is not active on this farm");
        jdbc.update("insert into farm_crop_stage_durations (farm_id, crop_profile_version_id, stage, duration_days,"
                        + " updated_by, updated_at) values (?,?,?,?,?,now())"
                        + " on conflict (farm_id, crop_profile_version_id, stage) do update set"
                        + " duration_days = excluded.duration_days, updated_by = excluded.updated_by, updated_at = now()",
                farmId, cropProfileVersionId, stage, durationDays, user);
    }

    public List<IrrigationLineDto> irrigationLines(UUID farmId) {
        return jdbc.query("select z.zone_id, l.id, l.code, l.name from zone_irrigation_lines z"
                        + " join irrigation_lines l on l.id = z.irrigation_line_id"
                        + " where z.farm_id = ? order by l.code",
                (rs, i) -> new IrrigationLineDto(rs.getString("zone_id") + ":" + rs.getString("id"),
                        rs.getObject("zone_id", UUID.class), rs.getObject("id", UUID.class),
                        rs.getString("code"), rs.getString("name")),
                farmId);
    }

    private void validateHarvestBatch(UUID farmId, UUID zoneId, UUID batchId, LocalDate harvestDate) {
        var rows = jdbc.queryForList(
                "select zone_id, status, start_date, end_date from batches where id = ? and farm_id = ?",
                batchId, farmId);
        if (rows.isEmpty()) {
            throw new ConflictException("batch does not belong to this farm");
        }
        Map<String, Object> row = rows.get(0);
        if (!zoneId.equals(row.get("zone_id"))) {
            throw new ConflictException("batch does not belong to this zone");
        }
        String status = (String) row.get("status");
        if (!"active".equals(status) && !"closed".equals(status)) {
            throw new ConflictException("batch is not harvestable in status " + status);
        }
        LocalDate start = ((java.sql.Date) row.get("start_date")).toLocalDate();
        java.sql.Date endSql = (java.sql.Date) row.get("end_date");
        LocalDate end = endSql == null ? null : endSql.toLocalDate();
        if (harvestDate.isBefore(start) || (end != null && !harvestDate.isBefore(end))) {
            throw new ConflictException("harvest date is outside the batch dates");
        }
    }

    private void requireSameRecord(String table, UUID id, UUID farmId, UUID user) {
        Integer same = jdbc.queryForObject("select count(*) from " + table
                + " where id = ? and farm_id = ? and recorded_by = ?", Integer.class, id, farmId, user);
        if (same == null || same == 0) throw new ConflictException("record id already used");
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
