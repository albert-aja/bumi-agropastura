package com.bumi.agropastura.loss;

import com.bumi.agropastura.dto.FieldOpsDtos.AttachmentRefDto;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public final class LossDtos {

    private LossDtos() {}

    /** A kind of costly loss; {@link #db()} is the value stored and sent over the API. */
    public enum LossType {
        CATTLE_DEATH("cattle_death", "livestock_event"),
        POND_MORTALITY("pond_mortality", "aqua_event"),
        HARVEST_WRITEOFF("harvest_writeoff", "harvest_write_off"),
        COLD_SPOILAGE("cold_spoilage", "cold_movement");

        private final String db;
        private final String photoSubject;

        LossType(String db, String photoSubject) {
            this.db = db;
            this.photoSubject = photoSubject;
        }

        /** The {@code attachments.subject_type} of a photo of the loss record. */
        public String photoSubject() {
            return photoSubject;
        }

        public static Optional<LossType> ofPhotoSubject(String subjectType) {
            return Arrays.stream(values()).filter(t -> t.photoSubject.equals(subjectType)).findFirst();
        }

        @JsonValue
        public String db() {
            return db;
        }

        @JsonCreator
        public static LossType fromDb(String value) {
            return Arrays.stream(values()).filter(t -> t.db.equals(value)).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("unknown loss type: " + value));
        }

        /** Head for cattle and ponds, bunches for harvest. */
        boolean limitedByQuantity() {
            return this != COLD_SPOILAGE;
        }

        boolean limitedByKg() {
            return this == POND_MORTALITY || this == COLD_SPOILAGE;
        }
    }

    /** The limit is reached by the day's total; a null limit does not count. */
    public record LossRuleDto(LossType lossType, boolean enabled, BigDecimal minQuantity, BigDecimal minKg) {}

    /**
     * {@code decision} is approved or rejected. A rejection needs a note, an approval without a photo a reason.
     * {@code confirmManualAdjustment} rejects a cattle loss although heads were added by hand since it.
     * {@code replacementTag} (with an optional RFID) is needed when the animal's tag or RFID is in use again.
     */
    public record LossDecisionRequest(@NotBlank String decision, @Size(max = 2000) String note,
                                      @Size(max = 2000) String noPhotoReason, Boolean confirmManualAdjustment,
                                      @Size(max = 64) String replacementTag,
                                      @Size(max = 64) String replacementRfid) {}

    /** {@code reversalId} is the entry a rejection appended; null when nothing had to be appended. */
    public record LossDecisionDto(String decision, String note, String noPhotoReason, UUID reversalId,
                                  UUID decidedBy, String decidedByName, OffsetDateTime decidedAt) {}

    /**
     * {@code status} is pending, approved or rejected; {@code decision} is null while pending. {@code eventKind} is
     * death, cull or trip for cattle and null otherwise. While a cattle loss is pending, {@code manualHeadsAdded}
     * counts heads added by manual adjustment since it, and {@code tagInUse} says its animal's tag or RFID is taken.
     */
    public record LossReviewDto(UUID id, LossType lossType, UUID recordId, UUID subjectId, String subjectLabel,
                                LocalDate day, BigDecimal quantity, BigDecimal kg, UUID recordedBy,
                                String recordedByName, OffsetDateTime createdAt, List<AttachmentRefDto> photos,
                                String status, LossDecisionDto decision, boolean selfSigned,
                                String eventKind, int manualHeadsAdded, boolean tagInUse) {}
}
