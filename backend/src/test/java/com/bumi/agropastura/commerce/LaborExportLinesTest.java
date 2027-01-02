package com.bumi.agropastura.commerce;

import com.bumi.agropastura.commerce.LaborExportLines.AttendanceSource;
import com.bumi.agropastura.commerce.LaborExportLines.LaborLine;
import com.bumi.agropastura.commerce.LaborExportLines.PieceSource;
import com.bumi.agropastura.commerce.LaborExportLines.SourceKey;
import com.bumi.agropastura.crews.CrewDtos.PieceRateDto;
import com.bumi.agropastura.crews.CrewDtos.WorkerDto;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class LaborExportLinesTest {

    private static final LocalDate DAY = LocalDate.of(2026, 5, 4);

    private static WorkerDto worker(String payBasis, String dailyRate) {
        return new WorkerDto(UUID.randomUUID(), null, null, "W1", "Worker", "employee", null, null, payBasis,
                dailyRate == null ? null : new BigDecimal(dailyRate), "IDR", true);
    }

    private static AttendanceSource attendance(WorkerDto w, String status) {
        return new AttendanceSource(UUID.randomUUID(), Set.of(), false, w.id(), DAY, status, null);
    }

    private static PieceSource piece(WorkerDto w, String task, String quantity) {
        return new PieceSource(UUID.randomUUID(), Set.of(), false, w.id(), null, DAY, task, "kg", new BigDecimal(quantity));
    }

    private static PieceRateDto rate(String task, String perUnit) {
        return new PieceRateDto(UUID.randomUUID(), null, null, task, "kg", new BigDecimal(perUnit), "IDR",
                DAY.minusDays(30), null);
    }

    private static LaborLine only(List<LaborLine> lines, String type, boolean priced) {
        List<LaborLine> found = lines.stream()
                .filter(l -> l.sourceType().equals(type) && (l.amountIdr() != null) == priced).toList();
        assertThat(found).hasSize(1);
        return found.get(0);
    }

    @Test
    void sameDayAttendanceAndPiecework_giveTwoPricedLines() {
        WorkerDto w = worker("mixed", "100000");
        List<LaborLine> lines = LaborExportLines.build(List.of(w), List.of(attendance(w, "present")),
                List.of(piece(w, "harvest", "10")), List.of(rate("harvest", "500")), Set.of());
        assertThat(lines).hasSize(2);
        assertThat(only(lines, "crew_attendance", true).amountIdr()).isEqualByComparingTo("100000.00");
        assertThat(only(lines, "crew_attendance", true).daysPresent()).isEqualTo(1);
        assertThat(only(lines, "crew_attendance", true).totalHours()).isNull();
        assertThat(only(lines, "crew_piece_entries", true).amountIdr()).isEqualByComparingTo("5000.00");
    }

    @Test
    void unpricedEntries_goToTheirOwnNullLine() {
        WorkerDto w = worker("piece", null);
        List<LaborLine> lines = LaborExportLines.build(List.of(w), List.of(),
                List.of(piece(w, "harvest", "1"), piece(w, "harvest", "2"), piece(w, "prune", "3")),
                List.of(rate("harvest", "100")), Set.of());
        assertThat(only(lines, "crew_piece_entries", true).sources()).hasSize(2);
        LaborLine unpriced = only(lines, "crew_piece_entries", false);
        assertThat(unpriced.sources()).isEmpty();
        assertThat(unpriced.missingReasons()).containsExactly("MISSING_PIECE_RATE:prune:kg");
    }

    @Test
    void pieceWorkerPresentWithoutEntries_isNull_NO_PIECE_ENTRIES() {
        WorkerDto w = worker("piece", null);
        List<LaborLine> lines = LaborExportLines.build(List.of(w), List.of(attendance(w, "present")), List.of(),
                List.of(), Set.of());
        assertThat(lines).singleElement().satisfies(l -> {
            assertThat(l.amountIdr()).isNull();
            assertThat(l.entryCount()).isZero();
            assertThat(l.missingReasons()).containsExactly("NO_PIECE_ENTRIES");
        });
    }

    @Test
    void workerWithNothingPayable_isLeftOut() {
        WorkerDto w = worker("daily", "100000");
        assertThat(LaborExportLines.build(List.of(w), List.of(attendance(w, "absent"), attendance(w, "leave")),
                List.of(), List.of(), Set.of())).isEmpty();
    }

    @Test
    void missingDailyRate_isNull() {
        WorkerDto w = worker("daily", null);
        assertThat(LaborExportLines.build(List.of(w), List.of(attendance(w, "present")), List.of(), List.of(), Set.of()))
                .singleElement().satisfies(l -> {
                    assertThat(l.amountIdr()).isNull();
                    assertThat(l.missingReasons()).containsExactly("MISSING_DAILY_RATE");
                });
    }

    @Test
    void correctedOrVoidedAfterExport_isNull_notPaidAgain() {
        WorkerDto w = worker("daily", "100000");
        UUID paid = UUID.randomUUID();
        Set<SourceKey> exported = Set.of(new SourceKey("crew_attendance", paid));
        for (boolean voided : new boolean[]{false, true}) {
            AttendanceSource correction = new AttendanceSource(UUID.randomUUID(), Set.of(paid), voided, w.id(), DAY, "present", null);
            assertThat(LaborExportLines.build(List.of(w), List.of(correction), List.of(), List.of(), exported))
                    .singleElement().satisfies(l -> {
                        assertThat(l.amountIdr()).isNull();
                        assertThat(l.missingReasons()).containsExactly("CORRECTED_AFTER_EXPORT");
                        assertThat(l.sources()).isEmpty();
                    });
        }
    }

    @Test
    void correctedBeforeExport_paysTheCorrectionOnly_andExportedRowIsSkipped() {
        WorkerDto w = worker("daily", "100000");
        AttendanceSource correction = new AttendanceSource(UUID.randomUUID(), Set.of(UUID.randomUUID()), false,
                w.id(), DAY, "half_day", null);
        assertThat(LaborExportLines.build(List.of(w), List.of(correction), List.of(), List.of(), Set.of()))
                .singleElement().satisfies(l -> assertThat(l.amountIdr()).isEqualByComparingTo("50000.00"));
        assertThat(LaborExportLines.build(List.of(w), List.of(correction), List.of(), List.of(),
                Set.of(new SourceKey("crew_attendance", correction.id())))).isEmpty();
    }

    @Test
    void lineRoundsOnce() {
        WorkerDto w = worker("piece", null);
        List<LaborLine> lines = LaborExportLines.build(List.of(w), List.of(),
                List.of(piece(w, "harvest", "0.5"), piece(w, "harvest", "0.5")), List.of(rate("harvest", "0.01")), Set.of());
        assertThat(only(lines, "crew_piece_entries", true).amountIdr()).isEqualByComparingTo("0.01");
    }
}
