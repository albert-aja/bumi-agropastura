package com.bumi.agropastura.controller;

import org.springframework.core.io.InputStreamResource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import java.util.concurrent.TimeUnit;
import com.bumi.agropastura.dto.ApiDtos.IdDto;
import com.bumi.agropastura.dto.FieldOpsDtos.*;
import com.bumi.agropastura.loss.LossAccess;
import com.bumi.agropastura.loss.LossDtos.LossType;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.*;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.io.InputStream;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Mobile Phase 2 field operations. Every handler checks role and the field_ops module first. */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class FieldOpsController {

    private static final String MODULE = "field_ops";

    private final FarmAccessGuard guard;
    private final ModuleConfigService modules;
    private final WorkOrderService workOrders;
    private final FieldReportService reports;
    private final AttachmentService attachments;
    private final IdempotencyService idempotency;
    private final LossAccess lossAccess;

    private record Caller(UUID user, UUID organizationId, Role role) {
    }

    private Caller caller(Authentication auth, UUID farmId, Role min) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireScope(user, farmId, min, "field_ops");
        Caller c = member(user, farmId);
        modules.requireEnabled(c.organizationId(), MODULE);
        return c;
    }

    private Caller member(UUID user, UUID farmId) {
        UUID org = guard.accessibleFarms(user).stream()
                .filter(f -> f.getId().equals(farmId)).findFirst()
                .orElseThrow(() -> new AccessDeniedException("access denied"))
                .getOrganizationId();
        return new Caller(user, org, guard.effectiveRole(user, farmId).orElse(Role.FIELD_OPERATOR));
    }

    /** Photos follow their record: a loss needs what the loss needs, a delivery needs the storeroom, the rest is field work. */
    private Caller photoCaller(Authentication auth, UUID farmId, String subjectType) {
        UUID user = FarmAccessGuard.userId(auth);
        Optional<LossType> loss = LossType.ofPhotoSubject(subjectType);
        if (loss.isPresent()) {
            lossAccess.require(user, farmId, loss.get(), Role.FIELD_OPERATOR);
            return member(user, farmId);
        }
        if ("goods_receipt".equals(subjectType)) {
            guard.requireScope(user, farmId, Role.FIELD_OPERATOR, "inventory");
            Caller c = member(user, farmId);
            modules.requireEnabled(c.organizationId(), "inventory");
            return c;
        }
        if ("loading_sheet".equals(subjectType) || "handover_receipt".equals(subjectType)) {
            guard.requireScope(user, farmId, Role.FIELD_OPERATOR, "commerce");
            Caller c = member(user, farmId);
            modules.requireEnabled(c.organizationId(), "commerce_b2b");
            return c;
        }
        return caller(auth, farmId, Role.FIELD_OPERATOR);
    }

    private void requireZone(Caller c, UUID farmId, UUID zoneId) {
        if (zoneId != null) guard.requireZoneInFarm(c.user(), farmId, zoneId, Role.FIELD_OPERATOR);
    }

    // ---------------------------------------------------------------- work orders
    @GetMapping("/farms/{farmId}/work-orders")
    public ResponseEntity<?> workOrders(Authentication auth, @PathVariable UUID farmId,
                                        @RequestParam(required = false) OffsetDateTime updatedSince,
                                        @RequestParam(required = false) Integer limit,
                                        @RequestParam(required = false) Integer offset,
                                        @RequestParam(defaultValue = "false") boolean paged) {
        caller(auth, farmId, Role.FIELD_OPERATOR);
        var page = workOrders.listPage(farmId, updatedSince,
                limit == null ? com.bumi.agropastura.dto.PageResponse.MAX_LIMIT : limit,
                offset == null ? 0 : offset);
        return com.bumi.agropastura.dto.PageResponse.respond(page, paged);
    }

    @PostMapping("/farms/{farmId}/work-orders")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto createWorkOrder(Authentication auth, @PathVariable UUID farmId,
                                 @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                 @Valid @RequestBody WorkOrderRequest r) {
        Caller c = caller(auth, farmId, Role.SUPERVISOR);
        requireZone(c, farmId, r.zoneId());
        // naming a unit or a herd needs the same gate as listing them
        if (r.equipmentId() != null) guard.requireScope(c.user(), farmId, Role.SUPERVISOR, "equipment");
        if (r.groupId() != null) {
            guard.requireScope(c.user(), farmId, Role.SUPERVISOR, "livestock");
            modules.requireEnabled(c.organizationId(), "livestock");
        }
        return idempotency.executeAtomic(farmId, c.user(), "POST /work-orders", key, r, 201,
                () -> new IdDto(workOrders.create(farmId, r, c.user())), IdDto.class);
    }

    @PostMapping("/farms/{farmId}/work-orders/{id}/begin")
    public WorkOrderDto start(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
                              @Valid @RequestBody StartRequest r) {
        Caller c = caller(auth, farmId, Role.FIELD_OPERATOR);
        return workOrders.start(farmId, id, r.at(), c.user(), c.role());
    }

    @PostMapping("/farms/{farmId}/work-orders/{id}/cancel")
    public WorkOrderDto cancel(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id) {
        caller(auth, farmId, Role.SUPERVISOR);
        return workOrders.cancel(farmId, id);
    }

    @PostMapping("/farms/{farmId}/work-orders/{id}/complete")
    public WorkOrderDto complete(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
                                 @Valid @RequestBody CompleteRequest r) {
        Caller c = caller(auth, farmId, Role.FIELD_OPERATOR);
        return workOrders.complete(farmId, id, r, c.user(), c.role());
    }

    @PostMapping("/farms/{farmId}/work-orders/{id}/checklist/{itemId}")
    public WorkOrderDto checklist(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
                                  @PathVariable UUID itemId, @Valid @RequestBody ChecklistRequest r) {
        Caller c = caller(auth, farmId, Role.FIELD_OPERATOR);
        return workOrders.setChecklistItem(farmId, id, itemId, r, c.user(), c.role());
    }

    @PostMapping("/farms/{farmId}/work-orders/{id}/rain-delay")
    public WorkOrderDto rainDelay(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
                                  @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                  @Valid @RequestBody(required = false) RainDelayRequest r) {
        Caller c = caller(auth, farmId, Role.FIELD_OPERATOR);
        OffsetDateTime at = r == null ? null : r.at();
        Object body = r == null ? new RainDelayRequest(null) : r;
        return idempotency.executeAtomic(farmId, c.user(),
                "POST /work-orders/" + id + "/rain-delay", key, body, 200,
                () -> workOrders.markRainDelayed(farmId, id, at, c.user(), c.role()),
                WorkOrderDto.class);
    }

    // ---------------------------------------------------------------- field reports
    @GetMapping("/farms/{farmId}/report-templates")
    public List<TemplateDto> templates(Authentication auth, @PathVariable UUID farmId,
                                       @RequestParam(defaultValue = "false") boolean all) {
        return reports.templates(caller(auth, farmId, Role.FIELD_OPERATOR).organizationId(), all);
    }

    @PostMapping("/farms/{farmId}/report-templates")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto createTemplate(Authentication auth, @PathVariable UUID farmId,
                                @Valid @RequestBody TemplateRequest r) {
        Caller c = caller(auth, farmId, Role.MANAGER);
        return new IdDto(reports.createTemplate(c.organizationId(), r, c.user()));
    }

    @GetMapping("/farms/{farmId}/field-reports")
    public ResponseEntity<?> fieldReports(Authentication auth, @PathVariable UUID farmId,
                                          @RequestParam(required = false) Integer limit,
                                          @RequestParam(required = false) Integer offset,
                                          @RequestParam(defaultValue = "false") boolean paged) {
        caller(auth, farmId, Role.FIELD_OPERATOR);
        var page = reports.recentPage(farmId,
                limit == null ? 100 : limit,
                offset == null ? 0 : offset);
        return com.bumi.agropastura.dto.PageResponse.respond(page, paged);
    }

    @PostMapping("/farms/{farmId}/field-reports")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto submitReport(Authentication auth, @PathVariable UUID farmId,
                              @Valid @RequestBody FieldReportRequest r) {
        Caller c = caller(auth, farmId, Role.FIELD_OPERATOR);
        requireZone(c, farmId, r.zoneId());
        return new IdDto(reports.submit(farmId, c.organizationId(), r, c.user()));
    }

    // ---------------------------------------------------------------- attachments
    @PostMapping("/farms/{farmId}/attachments/init")
    public AttachmentDto initUpload(Authentication auth, @PathVariable UUID farmId,
                                    @Valid @RequestBody AttachmentInitRequest r) {
        Caller c = photoCaller(auth, farmId, r.subjectType());
        if ("mill_ticket".equals(r.subjectType())) {
            guard.requireScope(c.user(), farmId, Role.FIELD_OPERATOR, "crop");
            modules.requireEnabled(c.organizationId(), "crop_plantation");
        }
        return attachments.init(farmId, r, c.user());
    }

    @PutMapping(value = "/farms/{farmId}/attachments/{id}/chunks", consumes = MediaType.APPLICATION_OCTET_STREAM_VALUE)
    public AttachmentDto uploadChunk(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
                                     @RequestParam long offset, InputStream body) throws IOException {
        Caller c = photoCaller(auth, farmId, attachments.subjectType(farmId, id));
        // one byte over the limit is enough to reject, without buffering an unbounded body
        return attachments.chunk(farmId, id, offset, body.readNBytes(256 * 1024 + 1), c.user());
    }

    @PostMapping("/farms/{farmId}/attachments/{id}/complete")
    public AttachmentDto completeUpload(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id) {
        Caller c = photoCaller(auth, farmId, attachments.subjectType(farmId, id));
        return attachments.complete(farmId, id, c.user());
    }

    @GetMapping("/farms/{farmId}/attachments/{id}/content")
    public ResponseEntity<InputStreamResource> content(Authentication auth, @PathVariable UUID farmId,
                                                       @PathVariable UUID id) {
        String subjectType = attachments.subjectType(farmId, id);
        Caller c = photoCaller(auth, farmId, subjectType);
        if ("mill_ticket".equals(subjectType)) {
            guard.requireScope(c.user(), farmId, Role.SUPERVISOR, "crop");
            modules.requireEnabled(c.organizationId(), "crop_plantation");
        }
        AttachmentService.Content file = attachments.content(farmId, id);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(file.contentType()))
                .contentLength(file.byteSize())
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline")
                .cacheControl(CacheControl.maxAge(5, TimeUnit.MINUTES).cachePrivate())
                .body(new InputStreamResource(file.body()));
    }
}
