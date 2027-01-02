package com.bumi.agropastura.commerce.dispatch;

import com.bumi.agropastura.commerce.CommerceAccess;
import com.bumi.agropastura.commerce.CommerceAccess.Caller;
import com.bumi.agropastura.commerce.dispatch.DispatchDtos.*;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.IdempotencyService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/** Loading sheet, delivery note and handover receipt. Open to dispatch clerks; no response carries money. */
@RestController
@RequestMapping("/api/v1/farms/{farmId}/commerce")
@RequiredArgsConstructor
public class DispatchDocumentController {

    private final CommerceAccess access;
    private final LoadingSheetService sheets;
    private final DeliveryNoteService notes;
    private final HandoverReceiptService receipts;
    private final IdempotencyService idempotency;

    private Caller clerk(Authentication auth, UUID farmId) {
        return access.require(auth, farmId, Role.FIELD_OPERATOR);
    }

    @GetMapping("/dispatchable-lots")
    public List<DispatchableLotDto> dispatchableLots(Authentication auth, @PathVariable UUID farmId) {
        clerk(auth, farmId);
        return sheets.dispatchableLots(farmId);
    }

    @GetMapping("/dispatchable-trips")
    public List<DispatchableTripDto> dispatchableTrips(Authentication auth, @PathVariable UUID farmId) {
        clerk(auth, farmId);
        return sheets.dispatchableTrips(farmId);
    }

    @GetMapping("/loading-sheets")
    public List<LoadingSheetDto> loadingSheets(Authentication auth, @PathVariable UUID farmId) {
        clerk(auth, farmId);
        return sheets.list(farmId);
    }

    @PostMapping("/loading-sheets")
    @ResponseStatus(HttpStatus.CREATED)
    public LoadingSheetDto createLoadingSheet(
            Authentication auth, @PathVariable UUID farmId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody LoadingSheetRequest req) {
        Caller c = clerk(auth, farmId);
        return idempotency.executeAtomic(farmId, c.user(), "POST /commerce/loading-sheets", key, req, 201,
                () -> sheets.create(farmId, c.organizationId(), req, c.user()), LoadingSheetDto.class);
    }

    @PutMapping("/loading-sheets/{sheetId}")
    public LoadingSheetDto updateLoadingSheet(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID sheetId,
            @Valid @RequestBody LoadingSheetRequest req) {
        Caller c = clerk(auth, farmId);
        return sheets.update(farmId, c.organizationId(), sheetId, req, c.user());
    }

    @PostMapping("/loading-sheets/{sheetId}/check")
    public LoadingSheetDto checkLoadingSheet(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID sheetId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key) {
        Caller c = clerk(auth, farmId);
        return idempotency.executeAtomic(farmId, c.user(), "POST /commerce/loading-sheets/" + sheetId + "/check", key,
                sheetId, 200, () -> sheets.check(farmId, sheetId, c.user()), LoadingSheetDto.class);
    }

    @PostMapping("/loading-sheets/{sheetId}/cancel")
    public LoadingSheetDto cancelLoadingSheet(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID sheetId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key) {
        Caller c = clerk(auth, farmId);
        return idempotency.executeAtomic(farmId, c.user(), "POST /commerce/loading-sheets/" + sheetId + "/cancel", key,
                sheetId, 200, () -> sheets.cancel(farmId, sheetId), LoadingSheetDto.class);
    }

    @GetMapping("/delivery-notes")
    public List<DeliveryNoteDto> deliveryNotes(Authentication auth, @PathVariable UUID farmId) {
        clerk(auth, farmId);
        return notes.list(farmId);
    }

    @PostMapping("/loading-sheets/{sheetId}/delivery-note")
    @ResponseStatus(HttpStatus.CREATED)
    public DeliveryNoteDto issueDeliveryNote(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID sheetId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody DeliveryNoteRequest req) {
        Caller c = clerk(auth, farmId);
        return idempotency.executeAtomic(farmId, c.user(), "POST /commerce/loading-sheets/" + sheetId + "/delivery-note",
                key, req, 201, () -> notes.issue(farmId, c.organizationId(), sheetId, req, c.user()),
                DeliveryNoteDto.class);
    }

    @PostMapping("/delivery-notes/{noteId}/correct")
    @ResponseStatus(HttpStatus.CREATED)
    public DeliveryNoteDto correctDeliveryNote(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID noteId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody DeliveryNoteRequest req) {
        Caller c = clerk(auth, farmId);
        return idempotency.executeAtomic(farmId, c.user(), "POST /commerce/delivery-notes/" + noteId + "/correct",
                key, req, 201, () -> notes.correct(farmId, c.organizationId(), noteId, req, c.user()),
                DeliveryNoteDto.class);
    }

    @GetMapping("/handover-receipts")
    public List<HandoverReceiptDto> handoverReceipts(Authentication auth, @PathVariable UUID farmId) {
        clerk(auth, farmId);
        return receipts.list(farmId);
    }

    @PostMapping("/handover-receipts")
    @ResponseStatus(HttpStatus.CREATED)
    public HandoverReceiptDto createHandoverReceipt(
            Authentication auth, @PathVariable UUID farmId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody HandoverReceiptRequest req) {
        Caller c = clerk(auth, farmId);
        return idempotency.executeAtomic(farmId, c.user(), "POST /commerce/handover-receipts", key, req, 201,
                () -> receipts.create(farmId, c.organizationId(), req, c.user()), HandoverReceiptDto.class);
    }

    @PostMapping("/handover-receipts/{receiptId}/no-photo")
    public HandoverReceiptDto waiveHandoverPhoto(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID receiptId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody NoPhotoRequest req) {
        Caller c = clerk(auth, farmId);
        return idempotency.executeAtomic(farmId, c.user(), "POST /commerce/handover-receipts/" + receiptId + "/no-photo",
                key, req, 200, () -> receipts.waivePhoto(farmId, c.organizationId(), receiptId, req.reason(), c.user()),
                HandoverReceiptDto.class);
    }
}
