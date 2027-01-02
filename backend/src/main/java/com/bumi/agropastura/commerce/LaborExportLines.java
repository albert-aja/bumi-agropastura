package com.bumi.agropastura.commerce;

import com.bumi.agropastura.crews.CrewDtos.PieceRateDto;
import com.bumi.agropastura.crews.CrewDtos.WorkerDto;
import com.bumi.agropastura.crews.CrewService;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Turns current crew records into gross labor export lines. Pure: no database. This is a gross summary for
 * the farm's own payroll, not a payslip. Pay that cannot be worked out stays {@code null}, never zero.
 */
public final class LaborExportLines {

    static final String ATTENDANCE = "crew_attendance";
    static final String PIECE = "crew_piece_entries";

    private LaborExportLines() {}

    public record SourceKey(String sourceType, UUID sourceId) {}

    /** The current revision of an attendance row; {@code corrects} holds every id it replaced. */
    public record AttendanceSource(UUID id, Set<UUID> corrects, boolean voided, UUID workerId, LocalDate workDate,
                                   String status, BigDecimal hoursWorked) {}

    public record PieceSource(UUID id, Set<UUID> corrects, boolean voided, UUID workerId, UUID crewId,
                              LocalDate workDate, String taskCode, String uomCode, BigDecimal quantity) {}

    public record PricedSource(SourceKey key, BigDecimal amount) {}

    public record LaborLine(WorkerDto worker, String sourceType, int entryCount, Integer daysPresent, Integer halfDays,
                            BigDecimal totalHours, BigDecimal amountIdr, List<String> missingReasons,
                            List<PricedSource> sources) {}

    /** One line per worker, source type and priced or unpriced. */
    private static final class Bucket {
        int entries;
        int present;
        int half;
        BigDecimal hours;
        final Set<String> reasons = new LinkedHashSet<>();
        final List<PricedSource> sources = new ArrayList<>();
    }

    private record BucketKey(UUID workerId, String sourceType, boolean priced) {}

    public static List<LaborLine> build(List<WorkerDto> workers, List<AttendanceSource> attendance,
                                        List<PieceSource> pieces, List<PieceRateDto> rates, Set<SourceKey> exported) {
        Map<UUID, WorkerDto> byId = workers.stream().collect(Collectors.toMap(WorkerDto::id, Function.identity()));
        Map<BucketKey, Bucket> buckets = new LinkedHashMap<>();
        Set<UUID> present = new LinkedHashSet<>();

        // A paid row that was later voided and typed in again has no link to the new row, so the new
        // row for that day is left for the manager instead of being paid a second time.
        Set<List<Object>> voidedDays = attendance.stream()
                .filter(a -> a.voided() && paidBefore(ATTENDANCE, a.corrects(), exported))
                .map(a -> List.<Object>of(a.workerId(), a.workDate()))
                .collect(Collectors.toSet());
        Set<List<Object>> voidedPieces = pieces.stream()
                .filter(p -> p.voided() && paidBefore(PIECE, p.corrects(), exported))
                .map(p -> List.<Object>of(p.workerId(), p.workDate(), p.taskCode(), p.uomCode()))
                .collect(Collectors.toSet());

        for (AttendanceSource a : attendance) {
            WorkerDto w = byId.get(a.workerId());
            if (w == null) continue;
            boolean worked = !a.voided() && ("present".equals(a.status()) || "half_day".equals(a.status()));
            if (worked) present.add(w.id());
            SourceKey key = new SourceKey(ATTENDANCE, a.id());
            if (exported.contains(key)) continue;
            if (paidBefore(ATTENDANCE, a.corrects(), exported)
                    || (worked && voidedDays.contains(List.<Object>of(a.workerId(), a.workDate())))) {
                unpriced(buckets, w.id(), ATTENDANCE, "CORRECTED_AFTER_EXPORT", a);
                continue;
            }
            if (!worked || "piece".equals(w.payBasis())) continue;
            if (w.dailyRateIdr() == null) {
                unpriced(buckets, w.id(), ATTENDANCE, "MISSING_DAILY_RATE", a);
                continue;
            }
            BigDecimal amount = "half_day".equals(a.status())
                    ? w.dailyRateIdr().multiply(new BigDecimal("0.5")) : w.dailyRateIdr();
            Bucket b = buckets.computeIfAbsent(new BucketKey(w.id(), ATTENDANCE, true), k -> new Bucket());
            count(b, a);
            b.sources.add(new PricedSource(key, amount));
        }

        Set<UUID> hasPieces = new LinkedHashSet<>();
        for (PieceSource p : pieces) {
            WorkerDto w = byId.get(p.workerId());
            if (w == null) continue;
            if (!p.voided()) hasPieces.add(w.id());
            SourceKey key = new SourceKey(PIECE, p.id());
            if (exported.contains(key)) continue;
            if (paidBefore(PIECE, p.corrects(), exported) || (!p.voided()
                    && voidedPieces.contains(List.<Object>of(p.workerId(), p.workDate(), p.taskCode(), p.uomCode())))) {
                unpriced(buckets, w.id(), PIECE, "CORRECTED_AFTER_EXPORT", null);
                continue;
            }
            if (p.voided()) continue;
            BigDecimal rate = CrewService.resolvePieceRate(rates, p.crewId() != null ? p.crewId() : w.crewId(),
                    p.taskCode(), p.uomCode(), p.workDate());
            if (rate == null) {
                unpriced(buckets, w.id(), PIECE, "MISSING_PIECE_RATE:" + p.taskCode() + ":" + p.uomCode(), null);
                continue;
            }
            Bucket b = buckets.computeIfAbsent(new BucketKey(w.id(), PIECE, true), k -> new Bucket());
            b.entries++;
            b.sources.add(new PricedSource(key, p.quantity().multiply(rate)));
        }

        // A piece worker who came to work but has no piece record is owed an unknown amount, not nothing.
        for (UUID id : present) {
            if ("piece".equals(byId.get(id).payBasis()) && !hasPieces.contains(id)) {
                buckets.computeIfAbsent(new BucketKey(id, PIECE, false), k -> new Bucket())
                        .reasons.add("NO_PIECE_ENTRIES");
            }
        }

        return buckets.entrySet().stream()
                .map(e -> line(byId.get(e.getKey().workerId()), e.getKey(), e.getValue()))
                .sorted(Comparator.comparing((LaborLine l) -> l.worker().code())
                        .thenComparing(LaborLine::sourceType)
                        .thenComparing(l -> l.amountIdr() == null))
                .toList();
    }

    private static boolean paidBefore(String type, Set<UUID> corrects, Set<SourceKey> exported) {
        return corrects.stream().anyMatch(id -> exported.contains(new SourceKey(type, id)));
    }

    private static void unpriced(Map<BucketKey, Bucket> buckets, UUID workerId, String type, String reason,
                                 AttendanceSource attendance) {
        Bucket b = buckets.computeIfAbsent(new BucketKey(workerId, type, false), k -> new Bucket());
        b.reasons.add(reason);
        if (attendance == null) b.entries++;
        else count(b, attendance);
    }

    private static void count(Bucket b, AttendanceSource a) {
        b.entries++;
        if (a.voided()) return;
        if ("present".equals(a.status())) b.present++;
        if ("half_day".equals(a.status())) b.half++;
        if (a.hoursWorked() != null) b.hours = Objects.requireNonNullElse(b.hours, BigDecimal.ZERO).add(a.hoursWorked());
    }

    private static LaborLine line(WorkerDto worker, BucketKey key, Bucket b) {
        boolean attendance = ATTENDANCE.equals(key.sourceType());
        BigDecimal amount = !key.priced() ? null : b.sources.stream().map(PricedSource::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
        return new LaborLine(worker, key.sourceType(), b.entries, attendance ? b.present : null,
                attendance ? b.half : null, b.hours, amount, List.copyOf(b.reasons), List.copyOf(b.sources));
    }
}
