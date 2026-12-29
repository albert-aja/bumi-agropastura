package com.bumi.agropastura.fertilizer;

import com.bumi.agropastura.dto.ApiDtos.IdDto;
import com.bumi.agropastura.fertilizer.FertilizerDtos.*;
import com.bumi.agropastura.platform.NutrientRecalcService;
import com.bumi.agropastura.service.ConflictException;
import com.bumi.agropastura.service.IdempotencyService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Block N/P/K ledger: soil baseline + homemade fertilizer (net of nitrogen loss) + purchased - crop removal.
 * Only inputs are stored; balances are computed on read, so a corrected policy also corrects old estimates.
 */
@Service
@RequiredArgsConstructor
public class NutrientBalanceService {

    private static final String BASELINE = "soil_baseline";
    private static final String PURCHASED = "purchased_input";
    private static final String REMOVAL = "crop_removal";

    private static final String ENTRIES = "select e.*, exists (select 1 from block_nutrient_entries v"
            + " where v.voids_entry_id = e.id) as voided from block_nutrient_entries e"
            + " where e.farm_id = ? and e.kind <> 'void'";

    private record Entry(UUID id, long seq, UUID blockId, String kind, LocalDate date, Npk npk, String note,
                         boolean voided, String pkUnit, UUID zoneId,
                         String sourceType, UUID sourceId, boolean isPlaceholder) {
    }

    private record Credit(UUID blockId, LocalDate date, String form, Npk npk, String pkUnit) {
    }

    private static final RowMapper<Entry> ENTRY = (rs, i) -> {
        String sourceType = rs.getString("source_type");
        if (sourceType == null) sourceType = AutomatedNpkFeedService.SOURCE_MANUAL;
        return new Entry(rs.getObject("id", UUID.class),
                rs.getLong("seq"), rs.getObject("block_id", UUID.class), rs.getString("kind"),
                rs.getObject("entry_date", LocalDate.class),
                new Npk(rs.getBigDecimal("n_kg"), rs.getBigDecimal("p_kg"), rs.getBigDecimal("k_kg")),
                rs.getString("note"), rs.getBoolean("voided"), rs.getString("pk_unit"),
                rs.getObject("zone_id", UUID.class), sourceType,
                rs.getObject("source_id", UUID.class), rs.getBoolean("is_placeholder"));
    };

    private final JdbcTemplate jdbc;
    private final FertilizerPolicyService policies;
    private final IdempotencyService idempotency;
    private final NutrientRecalcService recalc;

    // ---------------------------------------------------------------- entries

    @Transactional
    public IdDto addEntry(UUID farmId, NutrientEntryRequest r, String key, UUID user) {
        requireBlock(farmId, r.blockId());
        if (r.zoneId() != null) {
            requireZoneInBlock(farmId, r.blockId(), r.zoneId());
        }
        return idempotency.execute(farmId, user, "nutrient-entry", key, r, 201, () -> {
            UUID id = UUID.randomUUID();
            jdbc.update("insert into block_nutrient_entries (id, farm_id, block_id, zone_id, kind, entry_date, n_kg, p_kg,"
                            + " k_kg, note, recorded_by, pk_unit) values (?,?,?,?,?,?,?,?,?,?,?,?)",
                    id, farmId, r.blockId(), r.zoneId(), r.kind(), r.entryDate(), r.nKg(), r.pKg(), r.kKg(), r.note(), user, r.pkUnit());
            if (PURCHASED.equals(r.kind())) {
                if (recalc.lateBlockInput(farmId, r.blockId(), r.entryDate()) == 0) {
                    recalc.warnUnallocated(farmId, id.toString(), r.blockId(), r.nKg(), r.pKg(), r.kKg(),
                            r.entryDate(), "entryId");
                }
            }
            return new IdDto(id);
        }, IdDto.class);
    }

    @Transactional
    public IdDto voidEntry(UUID farmId, UUID entryId, String key, UUID user) {
        // one void at a time per entry, so the check below cannot race
        jdbc.query("select pg_advisory_xact_lock(hashtextextended(?, 0))", rs -> { }, "nutrient-void:" + entryId);
        return idempotency.execute(farmId, user, "nutrient-entry-void", key, entryId, 201, () -> {
            List<Map<String, Object>> found = jdbc.queryForList(
                    "select kind, block_id, entry_date from block_nutrient_entries where id = ? and farm_id = ?",
                    entryId, farmId);
            if (found.isEmpty()) throw new AccessDeniedException("access denied");
            String kind = (String) found.get(0).get("kind");
            if (kind.equals("void")) throw new IllegalArgumentException("a void cannot be voided");
            if (jdbc.queryForObject("select count(*) from block_nutrient_entries where voids_entry_id = ?",
                    Integer.class, entryId) > 0) {
                throw new ConflictException("entry is already voided");
            }
            UUID id = UUID.randomUUID();
            jdbc.update("insert into block_nutrient_entries (id, farm_id, block_id, zone_id, kind, entry_date, n_kg, p_kg,"
                            + " k_kg, voids_entry_id, recorded_by) select ?, farm_id, block_id, zone_id, 'void', entry_date,"
                            + " 0, 0, 0, id, ? from block_nutrient_entries where id = ?",
                    id, user, entryId);
            if (PURCHASED.equals(kind)) {
                UUID blockId = (UUID) found.get(0).get("block_id");
                LocalDate entryDate = ((java.sql.Date) found.get(0).get("entry_date")).toLocalDate();
                recalc.lateBlockInput(farmId, blockId, entryDate);
            }
            return new IdDto(id);
        }, IdDto.class);
    }

    public List<NutrientEntryDto> list(UUID farmId, UUID blockId) {
        String sql = ENTRIES + (blockId == null ? "" : " and e.block_id = ?")
                + " order by e.entry_date desc, e.seq desc";
        Object[] args = blockId == null ? new Object[]{farmId} : new Object[]{farmId, blockId};
        return jdbc.query(sql, ENTRY, args).stream()
                .map(e -> {
                    boolean autoFed = e.sourceType() != null && !AutomatedNpkFeedService.SOURCE_MANUAL.equals(e.sourceType());
                    return new NutrientEntryDto(e.id(), e.blockId(), e.kind(), e.date(), e.npk().n(), e.npk().p(),
                            e.npk().k(), e.note(), e.voided(), e.pkUnit(), e.zoneId(),
                            e.sourceType(), e.sourceId(), e.isPlaceholder(), autoFed);
                })
                .toList();
    }

    @Transactional
    public IdDto confirmEntryPkUnit(UUID farmId, UUID entryId, String pkUnit) {
        List<Map<String, Object>> found = jdbc.queryForList(
                "select e.kind, e.block_id, e.entry_date, e.pk_unit, exists (select 1 from block_nutrient_entries v"
                        + " where v.voids_entry_id = e.id) as voided"
                        + " from block_nutrient_entries e where e.id = ? and e.farm_id = ?",
                entryId, farmId);
        if (found.isEmpty()) throw new AccessDeniedException("access denied");
        Map<String, Object> row = found.get(0);
        String kind = (String) row.get("kind");
        boolean voided = Boolean.TRUE.equals(row.get("voided"));
        if ("void".equals(kind) || voided) {
            throw new IllegalArgumentException("cannot confirm unit on a void or voided entry");
        }
        if (row.get("pk_unit") != null) throw new ConflictException("pk_unit is already confirmed");
        int updated = jdbc.update(
                "update block_nutrient_entries set pk_unit = ? where id = ? and farm_id = ? and pk_unit is null",
                pkUnit, entryId, farmId);
        if (updated == 0) throw new ConflictException("pk_unit is already confirmed");
        if (PURCHASED.equals(kind)) {
            UUID blockId = (UUID) row.get("block_id");
            LocalDate entryDate = ((java.sql.Date) row.get("entry_date")).toLocalDate();
            recalc.lateBlockInput(farmId, blockId, entryDate);
        }
        return new IdDto(entryId);
    }

    @Transactional
    public IdDto confirmCreditPkUnit(UUID farmId, UUID creditId, String pkUnit) {
        List<Map<String, Object>> found = jdbc.queryForList(
                "select block_id, credit_date, pk_unit from fertilizer_nutrient_credits where id = ? and farm_id = ?",
                creditId, farmId);
        if (found.isEmpty()) throw new AccessDeniedException("access denied");
        Map<String, Object> row = found.get(0);
        if (row.get("pk_unit") != null) throw new ConflictException("pk_unit is already confirmed");
        int updated = jdbc.update(
                "update fertilizer_nutrient_credits set pk_unit = ? where id = ? and farm_id = ? and pk_unit is null",
                pkUnit, creditId, farmId);
        if (updated == 0) throw new ConflictException("pk_unit is already confirmed");
        UUID blockId = (UUID) row.get("block_id");
        LocalDate creditDate = ((java.sql.Date) row.get("credit_date")).toLocalDate();
        recalc.lateBlockInput(farmId, blockId, creditDate);
        return new IdDto(creditId);
    }

    // ---------------------------------------------------------------- balance

    /** Homemade fertilizer credited to a block between two dates (inclusive), nitrogen after loss. */
    Npk netCredits(UUID farmId, UUID organizationId, UUID blockId, LocalDate from, LocalDate to) {
        List<Credit> rows = credits(farmId, to).stream()
                .filter(c -> c.blockId().equals(blockId) && !c.date().isBefore(from)).toList();
        return net(organizationId, rows, new HashMap<>());
    }

    /** Sum of the live entries of one kind between two dates (inclusive). */
    Npk entries(UUID farmId, UUID blockId, String kind, LocalDate from, LocalDate to) {
        return sum(liveEntries(farmId, to).stream()
                .filter(e -> e.blockId().equals(blockId) && e.kind().equals(kind) && !e.date().isBefore(from))
                .map(Entry::npk));
    }

    /** Distinct non-null pk_unit values on live entries with non-zero P or K in [from, to]. */
    Set<String> entryPkUnits(UUID farmId, UUID blockId, String kind, LocalDate from, LocalDate to) {
        return liveEntries(farmId, to).stream()
                .filter(e -> e.blockId().equals(blockId) && e.kind().equals(kind) && !e.date().isBefore(from))
                .filter(e -> e.pkUnit() != null && (e.npk().p().signum() > 0 || e.npk().k().signum() > 0))
                .map(Entry::pkUnit)
                .collect(Collectors.toSet());
    }

    /** Distinct non-null pk_unit values on nutrient credits with non-zero P or K in [from, to]. */
    Set<String> creditPkUnits(UUID farmId, UUID blockId, LocalDate from, LocalDate to) {
        return credits(farmId, to).stream()
                .filter(c -> c.blockId().equals(blockId) && !c.date().isBefore(from))
                .filter(c -> c.pkUnit() != null && (c.npk().p().signum() > 0 || c.npk().k().signum() > 0))
                .map(Credit::pkUnit)
                .collect(Collectors.toSet());
    }

    public List<BlockBalanceDto> balances(UUID farmId, UUID organizationId, LocalDate asOf) {
        Map<UUID, List<Entry>> entries = liveEntries(farmId, asOf).stream()
                .collect(Collectors.groupingBy(Entry::blockId));
        Map<UUID, List<Credit>> credits = credits(farmId, asOf).stream()
                .collect(Collectors.groupingBy(Credit::blockId));
        Map<LocalDate, FertilizerPolicy> byDate = new HashMap<>();
        return jdbc.queryForList("select id from blocks where farm_id = ? order by code", UUID.class, farmId)
                .stream().map(block -> balance(block, asOf, entries.getOrDefault(block, List.of()),
                        credits.getOrDefault(block, List.of()), organizationId, byDate))
                .toList();
    }

    private BlockBalanceDto balance(UUID block, LocalDate asOf, List<Entry> entries, List<Credit> credits,
                                    UUID organizationId, Map<LocalDate, FertilizerPolicy> byDate) {
        Entry baseline = entries.stream().filter(e -> e.kind().equals(BASELINE))
                .max(Comparator.comparing(Entry::date).thenComparingLong(Entry::seq)).orElse(null);
        // the baseline is measured at the start of its day, so movements of that day count
        LocalDate from = baseline == null ? LocalDate.MIN : baseline.date();
        List<Credit> counted = credits.stream().filter(c -> !c.date().isBefore(from)).toList();
        Npk homemade = net(organizationId, counted, byDate);
        Npk raw = sum(counted.stream().map(Credit::npk));
        Npk purchased = sumKind(entries, PURCHASED, from);
        Npk removed = sumKind(entries, REMOVAL, from);
        Npk closing = baseline == null ? null : baseline.npk().plus(homemade).plus(purchased).minus(removed);
        return new BlockBalanceDto(block, asOf, baseline == null ? "NO_BASELINE" : "OK",
                baseline == null ? null : baseline.date(), baseline == null ? null : baseline.npk(), homemade,
                raw.n().subtract(homemade.n()), purchased, removed, closing);
    }

    private static Npk sumKind(List<Entry> entries, String kind, LocalDate from) {
        return sum(entries.stream().filter(e -> e.kind().equals(kind) && !e.date().isBefore(from)).map(Entry::npk));
    }

    private static Npk sum(java.util.stream.Stream<Npk> values) {
        return values.reduce(Npk.ZERO, Npk::plus);
    }

    private Npk net(UUID organizationId, List<Credit> credits, Map<LocalDate, FertilizerPolicy> byDate) {
        return sum(credits.stream().map(c -> {
            FertilizerPolicy p = byDate.computeIfAbsent(c.date(), d -> policies.inForce(organizationId, d));
            BigDecimal n = FertilizerMath.afterLoss(c.npk().n(), p.nLossPct(c.form()));
            return new Npk(n, c.npk().p(), c.npk().k());
        }));
    }

    private List<Entry> liveEntries(UUID farmId, LocalDate to) {
        return jdbc.query(ENTRIES + " and e.entry_date <= ?", ENTRY, farmId, to).stream()
                .filter(e -> !e.voided()).toList();
    }

    private List<Credit> credits(UUID farmId, LocalDate to) {
        return jdbc.query("select c.block_id, c.credit_date, coalesce(b.form, m.form), c.n_kg, c.p_kg, c.k_kg, c.pk_unit"
                        + " from fertilizer_nutrient_credits c left join fertilizer_batches b on b.id = c.batch_id"
                        + " left join manure_lots m on m.id = c.manure_lot_id"
                        + " where c.farm_id = ? and c.credit_date <= ?",
                (rs, i) -> new Credit(rs.getObject(1, UUID.class), rs.getObject(2, LocalDate.class), rs.getString(3),
                        new Npk(rs.getBigDecimal(4), rs.getBigDecimal(5), rs.getBigDecimal(6)), rs.getString(7)),
                farmId, to);
    }

    private void requireBlock(UUID farmId, UUID blockId) {
        if (jdbc.queryForObject("select count(*) from blocks where id = ? and farm_id = ?",
                Integer.class, blockId, farmId) == 0) {
            throw new AccessDeniedException("access denied");
        }
    }

    private void requireZoneInBlock(UUID farmId, UUID blockId, UUID zoneId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select block_id from zones where id = ? and farm_id = ?", zoneId, farmId);
        if (rows.isEmpty()) {
            throw new AccessDeniedException("access denied");
        }
        UUID zoneBlockId = (UUID) rows.get(0).get("block_id");
        if (!blockId.equals(zoneBlockId)) {
            throw new IllegalArgumentException("zone does not belong to block");
        }
    }
}
