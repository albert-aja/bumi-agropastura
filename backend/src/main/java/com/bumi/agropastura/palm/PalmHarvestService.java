package com.bumi.agropastura.palm;

import com.bumi.agropastura.dto.ApiDtos.IdDto;
import com.bumi.agropastura.lots.LotDtos.HarvestWriteDto;
import com.bumi.agropastura.lots.ProductionLotService;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.fertilizer.AutomatedNpkFeedService;
import com.bumi.agropastura.harvest.HarvestJobs;
import com.bumi.agropastura.harvest.HarvestRecordService;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.palm.PalmHarvestDtos.*;
import com.bumi.agropastura.palm.PalmHarvestMath.BlockCohortInput;
import com.bumi.agropastura.palm.PalmHarvestMath.RotationStats;
import com.bumi.agropastura.service.ConflictException;
import com.bumi.agropastura.service.IdempotencyService;
import com.bumi.agropastura.weather.RainGaugeLookup;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Append-only oil palm harvest (panen) service with block & planting-year aggregations. */
@Service
@RequiredArgsConstructor
public class PalmHarvestService {

    private final JdbcTemplate jdbc;
    private final IdempotencyService idempotency;
    private final FarmMapper farms;
    private final HarvestRecordService records;
    private final HarvestJobs harvestJobs;
    private final ProductionLotService lots;
    private final AutomatedNpkFeedService autoNpkFeeds;
    private final RainGaugeLookup rainGaugeLookup;

    public List<PalmBlockDto> blocks(UUID farmId) {
        Map<UUID, List<PalmBlockZoneDto>> zonesByBlock = zonesByBlock(farmId);
        return jdbc.query(
                "select b.id, b.farm_id, b.code, b.name, b.area_m2, b.planting_year, b.target_rotation_days,"
                        + " cbc.effective_palm_count as palm_count"
                        + " from blocks b"
                        + " left join current_block_palm_counts cbc on cbc.block_id = b.id and cbc.farm_id = b.farm_id"
                        + " where b.farm_id = ? order by b.code",
                (rs, i) -> toBlockDto(rs, zonesByBlock),
                farmId);
    }

    private Map<UUID, List<PalmBlockZoneDto>> zonesByBlock(UUID farmId) {
        Map<UUID, List<PalmBlockZoneDto>> map = new HashMap<>();
        jdbc.query(
                "select id, block_id, code, name from zones"
                        + " where farm_id = ? and is_active = true and block_id is not null order by code",
                rs -> {
                    map.computeIfAbsent(rs.getObject("block_id", UUID.class), k -> new ArrayList<>())
                            .add(new PalmBlockZoneDto(
                                    rs.getObject("id", UUID.class),
                                    rs.getString("code"),
                                    rs.getString("name")));
                },
                farmId);
        return map;
    }

    @Transactional
    public PalmBlockDto updateBlockProfile(UUID farmId, UUID blockId, PalmBlockProfileRequest r) {
        Integer exists = jdbc.queryForObject(
                "select count(*) from blocks where id = ? and farm_id = ?",
                Integer.class, blockId, farmId);
        if (exists == null || exists == 0) {
            throw new AccessDeniedException("access denied");
        }
        if (r.areaM2() != null) {
            jdbc.update(
                    "update blocks set planting_year = ?, target_rotation_days = ?, area_m2 = ?"
                            + " where id = ? and farm_id = ?",
                    r.plantingYear(), r.targetRotationDays(), r.areaM2(), blockId, farmId);
        } else {
            jdbc.update(
                    "update blocks set planting_year = ?, target_rotation_days = ?"
                            + " where id = ? and farm_id = ?",
                    r.plantingYear(), r.targetRotationDays(), blockId, farmId);
        }
        if (r.palmCount() != null) {
            jdbc.update("update blocks set palm_count = ? where id = ? and farm_id = ?", r.palmCount(), blockId, farmId);
        }
        Map<UUID, List<PalmBlockZoneDto>> zonesByBlock = zonesByBlock(farmId);
        return jdbc.queryForObject(
                "select b.id, b.farm_id, b.code, b.name, b.area_m2, b.planting_year, b.target_rotation_days,"
                        + " cbc.effective_palm_count as palm_count"
                        + " from blocks b"
                        + " left join current_block_palm_counts cbc on cbc.block_id = b.id and cbc.farm_id = b.farm_id"
                        + " where b.id = ? and b.farm_id = ?",
                (rs, i) -> toBlockDto(rs, zonesByBlock),
                blockId, farmId);
    }

    public IdDto record(UUID farmId, PalmHarvestRequest r, UUID user, String idempotencyKey) {
        HarvestWriteDto dto = recordWithLot(farmId, r, user, idempotencyKey);
        return new IdDto(dto.id());
    }

    public HarvestWriteDto recordWithLot(UUID farmId, PalmHarvestRequest r, UUID user, String idempotencyKey) {
        requireBlockInFarm(farmId, r.blockId());
        if (r.zoneId() != null) {
            requireZoneInBlock(farmId, r.blockId(), r.zoneId());
        }
        return idempotency.executeAtomic(
                farmId,
                user,
                "POST /palm-harvest/entries",
                idempotencyKey,
                r,
                201,
                () -> insertEntry(farmId, r, user),
                HarvestWriteDto.class);
    }

    private HarvestWriteDto insertEntry(UUID farmId, PalmHarvestRequest r, UUID user) {
        records.lock(farmId);
        if (records.isResend("palm_harvest_entries", r.id(), farmId, user)) {
            return lots.existingForOrigin(farmId, ProductionLotService.ORIGIN_PALM, r.id());
        }
        boolean voided = records.requireCorrectable("palm_harvest_entries", r.correctsId(), r.voided(), farmId);
        String harvester = blank(r.harvesterName()) ? null : r.harvesterName().trim();
        String grade = blank(r.grade()) ? null : r.grade().trim();
        jdbc.update(
                "insert into palm_harvest_entries ("
                        + "id, farm_id, block_id, zone_id, harvest_date, bunch_count, total_weight_kg,"
                        + " unharvested_bunches, uncollected_bunches, loose_fruit_loss_kg,"
                        + " harvester_name, note, observed_at, recorded_by, corrects_id, voided,"
                        + " grade, rejected_quantity"
                        + ") values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                r.id(),
                farmId,
                r.blockId(),
                r.zoneId(),
                Date.valueOf(r.harvestDate()),
                r.bunchCount(),
                r.totalWeightKg(),
                r.unharvestedBunches(),
                r.uncollectedBunches(),
                r.looseFruitLossKg(),
                harvester,
                r.note(),
                deviceTime(r.observedAt()),
                user,
                r.correctsId(),
                voided,
                grade,
                r.rejectedQuantity());
        HarvestWriteDto lotDto = lots.onPalmHarvest(
                farmId, r.id(), r.blockId(), r.zoneId(), r.harvestDate(),
                r.bunchCount(), r.totalWeightKg(), grade, r.rejectedQuantity(),
                r.correctsId(), voided, user);
        harvestJobs.palmHarvest(farmId, r.blockId(), r.zoneId(), r.harvestDate());
        autoNpkFeeds.feedFromPalmHarvest(farmId, r.id(), r.blockId(), r.zoneId(),
                r.totalWeightKg(), r.harvestDate(), r.correctsId(), voided, user);
        if (r.correctsId() != null) {
            jdbc.query("select block_id, zone_id, harvest_date from palm_harvest_entries where id = ?", rs -> {
                harvestJobs.palmHarvest(
                        farmId,
                        rs.getObject("block_id", UUID.class),
                        rs.getObject("zone_id", UUID.class),
                        rs.getObject("harvest_date", LocalDate.class));
            }, r.correctsId());
        }
        return lotDto;
    }

    public List<PalmHarvestEntryDto> entries(UUID farmId, UUID blockId, LocalDate from, LocalDate to, int limit) {
        return entriesPage(farmId, blockId, from, to, limit, 0).items();
    }

    public com.bumi.agropastura.dto.PageResponse<PalmHarvestEntryDto> entriesPage(
            UUID farmId, UUID blockId, LocalDate from, LocalDate to, int limit, int offset) {
        int capped = com.bumi.agropastura.dto.PageResponse.clampLimit(limit);
        int safeOffset = com.bumi.agropastura.dto.PageResponse.clampOffset(offset);
        StringBuilder where = new StringBuilder(" where e.farm_id = ?");
        List<Object> filterParams = new ArrayList<>();
        filterParams.add(farmId);
        if (blockId != null) {
            where.append(" and e.block_id = ?");
            filterParams.add(blockId);
        }
        if (from != null) {
            where.append(" and e.harvest_date >= ?");
            filterParams.add(Date.valueOf(from));
        }
        if (to != null) {
            where.append(" and e.harvest_date <= ?");
            filterParams.add(Date.valueOf(to));
        }
        Long totalObj = jdbc.queryForObject(
                "select count(*) from current_palm_harvest_entries e" + where,
                Long.class, filterParams.toArray());
        long total = totalObj == null ? 0L : totalObj;
        String sql = "select e.id, e.block_id, b.code as block_code, b.name as block_name, e.zone_id,"
                + " e.harvest_date, e.bunch_count, e.total_weight_kg,"
                + " e.unharvested_bunches, e.uncollected_bunches, e.loose_fruit_loss_kg,"
                + " e.harvester_name, e.note, e.observed_at, e.recorded_by,"
                + " rd.delay_reason, rd.delay_rainfall_mm, rd.delayed_at, rd.delayed_by"
                + " from current_palm_harvest_entries e"
                + " join blocks b on b.id = e.block_id and b.farm_id = e.farm_id"
                + " left join lateral ("
                + "   select d.delay_reason, d.delay_rainfall_mm, d.delayed_at, d.delayed_by"
                + "   from palm_harvest_rain_delays d"
                + "   where d.farm_id = e.farm_id and d.harvest_entry_id = e.id"
                + "   order by d.created_at desc, d.id desc limit 1"
                + " ) rd on true"
                + where
                + " order by e.harvest_date desc, e.observed_at desc, e.created_at desc, e.id desc limit ? offset ?";
        List<Object> params = new ArrayList<>(filterParams);
        params.add(capped);
        params.add(safeOffset);

        List<PalmHarvestEntryDto> items = jdbc.query(sql, (rs, i) -> toEntryDto(rs), params.toArray());
        return com.bumi.agropastura.dto.PageResponse.of(items, capped, safeOffset, total);
    }

    /** Appends a rain-delay tag for an oil palm harvest entry, stamping its farm-local day rainfall (NULL if missing). */
    public PalmHarvestEntryDto markRainDelayed(UUID farmId, UUID entryId, OffsetDateTime at,
                                               UUID user, String idempotencyKey) {
        Object body = new PalmRainDelayRequest(at);
        return idempotency.executeAtomic(
                farmId,
                user,
                "POST /palm-harvest/entries/" + entryId + "/rain-delay",
                idempotencyKey,
                body,
                200,
                () -> insertRainDelay(farmId, entryId, at, user),
                PalmHarvestEntryDto.class);
    }

    private PalmHarvestEntryDto insertRainDelay(UUID farmId, UUID entryId, OffsetDateTime at, UUID user) {
        record EntryRef(UUID blockId, UUID zoneId, LocalDate harvestDate) {}
        EntryRef ref = jdbc.query(
                "select block_id, zone_id, harvest_date from current_palm_harvest_entries"
                        + " where id = ? and farm_id = ?",
                (rs, i) -> new EntryRef(
                        rs.getObject("block_id", UUID.class),
                        rs.getObject("zone_id", UUID.class),
                        rs.getObject("harvest_date", LocalDate.class)),
                entryId, farmId).stream().findFirst()
                .orElseThrow(() -> new AccessDeniedException("access denied"));

        Timestamp delayedAt = at == null ? Timestamp.from(Instant.now()) : deviceTime(at);
        Farm farm = farms.selectById(farmId);
        ZoneId tz = (farm != null && farm.getTimezone() != null && !farm.getTimezone().isBlank())
                ? ZoneId.of(farm.getTimezone())
                : ZoneId.of("Asia/Jakarta");

        BigDecimal rainMm = null;
        if (ref.zoneId() != null) {
            rainMm = rainGaugeLookup.zoneDailyRainMm(farmId, ref.zoneId(), ref.harvestDate(), tz).orElse(null);
        }
        if (rainMm == null) {
            rainMm = rainGaugeLookup.blockDailyRainMm(farmId, ref.blockId(), ref.harvestDate(), tz).orElse(null);
        }

        jdbc.update(
                "insert into palm_harvest_rain_delays ("
                        + "farm_id, harvest_entry_id, block_id, zone_id, delay_date,"
                        + " delay_reason, delay_rainfall_mm, delayed_at, delayed_by"
                        + ") values (?,?,?,?,?,'rain_delayed',?,?,?)",
                farmId, entryId, ref.blockId(), ref.zoneId(), Date.valueOf(ref.harvestDate()),
                rainMm, delayedAt, user);

        return jdbc.queryForObject(
                "select e.id, e.block_id, b.code as block_code, b.name as block_name, e.zone_id,"
                        + " e.harvest_date, e.bunch_count, e.total_weight_kg,"
                        + " e.unharvested_bunches, e.uncollected_bunches, e.loose_fruit_loss_kg,"
                        + " e.harvester_name, e.note, e.observed_at, e.recorded_by,"
                        + " rd.delay_reason, rd.delay_rainfall_mm, rd.delayed_at, rd.delayed_by"
                        + " from current_palm_harvest_entries e"
                        + " join blocks b on b.id = e.block_id and b.farm_id = e.farm_id"
                        + " left join lateral ("
                        + "   select d.delay_reason, d.delay_rainfall_mm, d.delayed_at, d.delayed_by"
                        + "   from palm_harvest_rain_delays d"
                        + "   where d.farm_id = e.farm_id and d.harvest_entry_id = e.id"
                        + "   order by d.created_at desc, d.id desc limit 1"
                        + " ) rd on true"
                        + " where e.id = ? and e.farm_id = ?",
                (rs, i) -> toEntryDto(rs),
                entryId, farmId);
    }

    private static PalmHarvestEntryDto toEntryDto(ResultSet rs) throws SQLException {
        int bunches = rs.getInt("bunch_count");
        BigDecimal weight = rs.getBigDecimal("total_weight_kg");
        return new PalmHarvestEntryDto(
                rs.getObject("id", UUID.class),
                rs.getObject("block_id", UUID.class),
                rs.getString("block_code"),
                rs.getString("block_name"),
                rs.getObject("zone_id", UUID.class),
                rs.getObject("harvest_date", LocalDate.class),
                bunches,
                weight,
                PalmHarvestMath.averageBunchWeightKg(bunches, weight),
                (Integer) rs.getObject("unharvested_bunches"),
                (Integer) rs.getObject("uncollected_bunches"),
                rs.getBigDecimal("loose_fruit_loss_kg"),
                rs.getString("harvester_name"),
                rs.getString("note"),
                rs.getObject("observed_at", OffsetDateTime.class),
                rs.getObject("recorded_by", UUID.class),
                rs.getString("delay_reason"),
                rs.getBigDecimal("delay_rainfall_mm"),
                rs.getObject("delayed_at", OffsetDateTime.class),
                rs.getObject("delayed_by", UUID.class));
    }

    public PalmHarvestSummaryDto summary(UUID farmId, LocalDate from, LocalDate to) {
        Farm farm = farms.selectById(farmId);
        ZoneId tz = (farm != null && farm.getTimezone() != null && !farm.getTimezone().isBlank())
                ? ZoneId.of(farm.getTimezone())
                : ZoneId.of("Asia/Jakarta");
        LocalDate asOf = LocalDate.now(tz);
        LocalDate toDate = to != null ? to : asOf;
        LocalDate fromDate = from != null ? from : toDate.minusDays(89);
        if (fromDate.isAfter(toDate)) {
            throw new IllegalArgumentException("from must be on or before to");
        }

        List<PalmBlockDto> blockList = blocks(farmId);

        Map<UUID, LocalDate> lastDates = new HashMap<>();
        jdbc.query(
                "select block_id, max(harvest_date) as last_date"
                        + " from current_palm_harvest_entries"
                        + " where farm_id = ? and harvest_date <= ?"
                        + " group by block_id",
                rs -> {
                    lastDates.put(
                            rs.getObject("block_id", UUID.class),
                            rs.getObject("last_date", LocalDate.class));
                },
                farmId, Date.valueOf(toDate));

        Map<UUID, List<EntryRow>> byBlock = new HashMap<>();
        jdbc.query(
                "select block_id, harvest_date, bunch_count, total_weight_kg,"
                        + " unharvested_bunches, uncollected_bunches, loose_fruit_loss_kg"
                        + " from current_palm_harvest_entries"
                        + " where farm_id = ? and harvest_date between ? and ?",
                rs -> {
                    UUID bId = rs.getObject("block_id", UUID.class);
                    byBlock.computeIfAbsent(bId, k -> new ArrayList<>()).add(new EntryRow(
                            rs.getObject("harvest_date", LocalDate.class),
                            rs.getInt("bunch_count"),
                            rs.getBigDecimal("total_weight_kg"),
                            (Integer) rs.getObject("unharvested_bunches"),
                            (Integer) rs.getObject("uncollected_bunches"),
                            rs.getBigDecimal("loose_fruit_loss_kg")));
                },
                farmId, Date.valueOf(fromDate), Date.valueOf(toDate));

        List<PalmBlockSummaryDto> blockSummaries = new ArrayList<>(blockList.size());
        List<BlockCohortInput> cohortInputs = new ArrayList<>(blockList.size());

        int totalEntries = 0;
        long totalBunches = 0;
        long totalWeighedBunches = 0;
        BigDecimal totalWeighedKg = null;
        BigDecimal totalAreaM2 = null;
        BigDecimal yieldKg = null;
        BigDecimal yieldAreaM2 = null;
        Long totalLosses = null;
        BigDecimal totalLooseKg = null;

        for (PalmBlockDto b : blockList) {
            List<EntryRow> rows = byBlock.getOrDefault(b.id(), List.of());
            List<LocalDate> dates = new ArrayList<>(rows.size());
            long bunches = 0;
            long weighedBunches = 0;
            BigDecimal weighedKg = null;
            Long unharvested = null;
            Long uncollected = null;
            BigDecimal looseKg = null;

            for (EntryRow row : rows) {
                dates.add(row.harvestDate());
                bunches += row.bunchCount();
                if (row.totalWeightKg() != null) {
                    weighedBunches += row.bunchCount();
                    weighedKg = weighedKg == null ? row.totalWeightKg() : weighedKg.add(row.totalWeightKg());
                }
                if (row.unharvestedBunches() != null) {
                    unharvested = (unharvested == null ? 0L : unharvested) + row.unharvestedBunches();
                }
                if (row.uncollectedBunches() != null) {
                    uncollected = (uncollected == null ? 0L : uncollected) + row.uncollectedBunches();
                }
                if (row.looseFruitLossKg() != null) {
                    looseKg = looseKg == null ? row.looseFruitLossKg() : looseKg.add(row.looseFruitLossKg());
                }
            }

            Long blockLosses = PalmHarvestMath.totalBunchLosses(unharvested, uncollected);
            RotationStats rot = PalmHarvestMath.rotationStats(
                    dates, lastDates.get(b.id()), toDate, b.targetRotationDays());
            BigDecimal abw = PalmHarvestMath.averageBunchWeightKg(weighedBunches, weighedKg);
            BigDecimal yield = PalmHarvestMath.yieldTonPerHa(weighedKg, b.areaM2());
            BigDecimal lossRate = PalmHarvestMath.lossRatePct(bunches, blockLosses);

            blockSummaries.add(new PalmBlockSummaryDto(
                    b.id(),
                    b.code(),
                    b.name(),
                    b.plantingYear(),
                    b.targetRotationDays(),
                    b.areaM2(),
                    b.areaHa(),
                    rows.size(),
                    bunches,
                    weighedBunches,
                    weighedKg,
                    abw,
                    yield,
                    b.palmCount(),
                    PalmHarvestMath.palmsPerHa(b.palmCount(), b.areaM2()),
                    PalmHarvestMath.kgPerPalm(weighedKg, b.palmCount()),
                    unharvested,
                    uncollected,
                    blockLosses,
                    looseKg,
                    lossRate,
                    rot.lastHarvestDate(),
                    rot.latestRotationDays(),
                    rot.avgRotationDays(),
                    rot.daysSinceLastHarvest(),
                    rot.rotationOverdue(),
                    b.zones()));

            cohortInputs.add(new BlockCohortInput(
                    b.plantingYear(),
                    b.areaM2(),
                    bunches,
                    weighedBunches,
                    weighedKg,
                    blockLosses,
                    looseKg));

            totalEntries += rows.size();
            totalBunches += bunches;
            totalWeighedBunches += weighedBunches;
            if (weighedKg != null) {
                totalWeighedKg = totalWeighedKg == null ? weighedKg : totalWeighedKg.add(weighedKg);
                if (b.areaM2() != null && b.areaM2().signum() > 0) {
                    yieldKg = yieldKg == null ? weighedKg : yieldKg.add(weighedKg);
                    yieldAreaM2 = yieldAreaM2 == null ? b.areaM2() : yieldAreaM2.add(b.areaM2());
                }
            }
            if (b.areaM2() != null && b.areaM2().signum() > 0) {
                totalAreaM2 = totalAreaM2 == null ? b.areaM2() : totalAreaM2.add(b.areaM2());
            }
            if (blockLosses != null) {
                totalLosses = (totalLosses == null ? 0L : totalLosses) + blockLosses;
            }
            if (looseKg != null) {
                totalLooseKg = totalLooseKg == null ? looseKg : totalLooseKg.add(looseKg);
            }
        }

        return new PalmHarvestSummaryDto(
                fromDate,
                toDate,
                asOf,
                totalEntries,
                totalBunches,
                totalWeighedBunches,
                totalWeighedKg,
                PalmHarvestMath.averageBunchWeightKg(totalWeighedBunches, totalWeighedKg),
                PalmHarvestMath.areaHa(totalAreaM2),
                PalmHarvestMath.yieldTonPerHa(yieldKg, yieldAreaM2),
                totalLosses,
                totalLooseKg,
                PalmHarvestMath.lossRatePct(totalBunches, totalLosses),
                blockSummaries,
                PalmHarvestMath.byPlantingYear(cohortInputs));
    }

    private void requireBlockInFarm(UUID farmId, UUID blockId) {
        Integer count = jdbc.queryForObject(
                "select count(*) from blocks where id = ? and farm_id = ?",
                Integer.class, blockId, farmId);
        if (count == null || count == 0) {
            throw new AccessDeniedException("access denied");
        }
    }

    private void requireZoneInBlock(UUID farmId, UUID blockId, UUID zoneId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select block_id from zones where id = ? and farm_id = ?",
                zoneId, farmId);
        if (rows.isEmpty()) {
            throw new AccessDeniedException("access denied");
        }
        UUID zoneBlockId = (UUID) rows.get(0).get("block_id");
        if (zoneBlockId != null && !zoneBlockId.equals(blockId)) {
            throw new IllegalArgumentException("zone does not belong to block");
        }
    }

    /** Mirrors current_block_palm_counts: non-cleared stand counts override manual blocks.palm_count without mutating it. */
    static Integer effectivePalmCount(int standCount, int standPalmSum, Integer manualPalmCount) {
        return standCount > 0 ? Integer.valueOf(Math.max(0, standPalmSum)) : manualPalmCount;
    }

    private static PalmBlockDto toBlockDto(ResultSet rs, Map<UUID, List<PalmBlockZoneDto>> zonesByBlock) throws SQLException {
        UUID id = rs.getObject("id", UUID.class);
        BigDecimal areaM2 = rs.getBigDecimal("area_m2");
        return new PalmBlockDto(
                id,
                rs.getObject("farm_id", UUID.class),
                rs.getString("code"),
                rs.getString("name"),
                areaM2,
                PalmHarvestMath.areaHa(areaM2),
                (Integer) rs.getObject("planting_year"),
                (Integer) rs.getObject("target_rotation_days"),
                (Integer) rs.getObject("palm_count"),
                List.copyOf(zonesByBlock.getOrDefault(id, List.of())));
    }

    private static Timestamp deviceTime(OffsetDateTime at) {
        if (at.toInstant().isAfter(Instant.now().plusSeconds(300))) {
            throw new IllegalArgumentException("timestamp is in the future; check the device clock");
        }
        return Timestamp.from(at.toInstant());
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    private record EntryRow(
            LocalDate harvestDate,
            int bunchCount,
            BigDecimal totalWeightKg,
            Integer unharvestedBunches,
            Integer uncollectedBunches,
            BigDecimal looseFruitLossKg) {
    }
}
