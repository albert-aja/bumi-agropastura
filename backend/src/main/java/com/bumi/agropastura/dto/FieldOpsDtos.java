package com.bumi.agropastura.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class FieldOpsDtos {

    private FieldOpsDtos() {
    }

    public record ChecklistItemDto(UUID id, int position, String label, boolean required, boolean done,
                                   OffsetDateTime doneAt, String watchOut) {
    }

    /** At most one of zone, equipment and herd is the target; {@code targetName} is its name. */
    public record WorkOrderDto(UUID id, UUID zoneId, UUID equipmentId, UUID groupId, String targetName,
                               String title, String description, String status, String priority, UUID assignedTo,
                               LocalDate dueDate, OffsetDateTime createdAt, OffsetDateTime startedAt,
                               OffsetDateTime completedAt, String completionNote, OffsetDateTime updatedAt,
                               List<ChecklistItemDto> checklist, List<AttachmentRefDto> attachments,
                               String delayReason, java.math.BigDecimal delayRainfallMm,
                               OffsetDateTime delayedAt, UUID delayedBy) {
    }

    /** A finished photo; its bytes come from {@code /attachments/{id}/content}. */
    public record AttachmentRefDto(UUID id, String fileName, String contentType, long byteSize) {
    }

    public record ChecklistItemRequest(@NotBlank @Size(max = 200) String label, Boolean required,
                                       @Size(max = 200) String watchOut) {
    }

    public record WorkOrderRequest(UUID zoneId, UUID equipmentId, UUID groupId, @NotBlank @Size(max = 200) String title,
                                   @Size(max = 2000) String description,
                                   @Pattern(regexp = "low|normal|high") String priority,
                                   UUID assignedTo, LocalDate dueDate,
                                   @Size(max = 50) List<@Valid @NotNull ChecklistItemRequest> checklist,
                                   @Size(max = 20) List<@NotNull UUID> attachmentIds) {
        public WorkOrderRequest(UUID zoneId, UUID equipmentId, UUID groupId, String title,
                                String description, String priority, UUID assignedTo, LocalDate dueDate,
                                List<ChecklistItemRequest> checklist) {
            this(zoneId, equipmentId, groupId, title, description, priority, assignedTo, dueDate, checklist, null);
        }
    }

    /** {@code at} is the device time of the action, so offline work keeps its real timestamp. */
    public record StartRequest(@NotNull OffsetDateTime at) {
    }

    public record RainDelayRequest(OffsetDateTime at) {
    }

    public record CompleteRequest(@NotNull OffsetDateTime at, @Size(max = 2000) String note) {
    }

    public record ChecklistRequest(@NotNull Boolean done, @NotNull OffsetDateTime at) {
    }

    /** Either label may be blank or absent; clients then show the code. */
    public record OptionLabelDto(@Size(max = 100) String labelEn, @Size(max = 100) String labelId) {
    }

    /** {@code options} stay plain codes so older apps keep working; labels are a separate map by code. */
    public record TemplateFieldDto(@NotBlank @Pattern(regexp = "[a-zA-Z][a-zA-Z0-9_]{0,39}") String key,
                                   @NotBlank @Pattern(regexp = "text|number|boolean|choice") String type,
                                   boolean required, @NotBlank String labelEn, @NotBlank String labelId,
                                   List<String> options,
                                   @JsonInclude(JsonInclude.Include.NON_NULL)
                                   Map<String, @Valid @NotNull OptionLabelDto> optionLabels) {
    }

    public record TemplateDto(UUID id, String code, int version, String kind, String nameEn, String nameId,
                              List<TemplateFieldDto> fields, boolean global) {
    }

    public record TemplateRequest(@NotBlank @Pattern(regexp = "[A-Z0-9_]{1,40}") String code,
                                  @NotBlank @Pattern(regexp = "report|inspection") String kind,
                                  @NotBlank String nameEn, @NotBlank String nameId,
                                  @NotEmpty @Size(max = 40) List<@Valid @NotNull TemplateFieldDto> fields) {
    }

    public record FieldReportRequest(@NotNull UUID id, @NotNull UUID templateId, UUID zoneId, UUID workOrderId,
                                     @NotNull Map<String, Object> answers,
                                     @DecimalMin("-90") @DecimalMax("90") Double latitude,
                                     @DecimalMin("-180") @DecimalMax("180") Double longitude,
                                     @PositiveOrZero Double accuracyM,
                                     @NotNull OffsetDateTime observedAt) {
    }

    public record FieldReportDto(UUID id, UUID templateId, UUID zoneId, UUID workOrderId,
                                 Map<String, Object> answers, Double latitude, Double longitude, Double accuracyM,
                                 OffsetDateTime observedAt, UUID reportedBy, OffsetDateTime createdAt,
                                 List<AttachmentRefDto> attachments) {
    }

    public record AttachmentInitRequest(@NotNull UUID clientId,
                                        @NotBlank @Pattern(regexp = "work_order|field_report|fire_stop|mill_ticket|trip_paper|goods_receipt|contractor_progress"
                                                + "|livestock_event|aqua_event|harvest_write_off|cold_movement"
                                                + "|loading_sheet|handover_receipt") String subjectType,
                                        @NotNull UUID subjectId, @NotBlank @Size(max = 200) String fileName,
                                        @NotBlank @Pattern(regexp = "image/jpeg|image/png") String contentType,
                                        @Positive long byteSize,
                                        @NotBlank @Pattern(regexp = "[0-9a-f]{64}") String sha256) {
    }

    public record AttachmentDto(UUID id, long receivedBytes, long byteSize, String status, int chunkSize) {
    }
}
