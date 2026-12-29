package com.bumi.agropastura.controller;

import com.bumi.agropastura.service.UnregisteredModuleVersionException;
import com.bumi.agropastura.service.ConflictException;
import com.bumi.agropastura.service.IdempotencyKeyReusedException;
import com.bumi.agropastura.setup.SetupException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(IllegalArgumentException.class)
    ProblemDetail badRequest(IllegalArgumentException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
    }

    @ExceptionHandler(DuplicateKeyException.class)
    ProblemDetail duplicate(DuplicateKeyException e) {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "already exists");
        body.setProperty("code", "DUPLICATE_CODE");
        return body;
    }

    /** CHECK / FK violations that slipped past validation; do not leak SQL text. */
    @ExceptionHandler(DataIntegrityViolationException.class)
    ProblemDetail integrity(DataIntegrityViolationException e) {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_ENTITY, "data violates a database constraint");
        body.setProperty("code", "VALIDATION_ERROR");
        return body;
    }

    /** Carries a code, so a client can tell "already recorded" from any other conflict. */
    @ExceptionHandler(IdempotencyKeyReusedException.class)
    ProblemDetail keyReused(IdempotencyKeyReusedException e) {
        ProblemDetail body = conflict(e);
        body.setProperty("code", "IDEMPOTENCY_KEY_REUSED");
        return body;
    }

    @ExceptionHandler(UnregisteredModuleVersionException.class)
    ProblemDetail unregisteredModule(UnregisteredModuleVersionException e) {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
        body.setProperty("code", "UNREGISTERED_MODULE_VERSION");
        return body;
    }

    /** Server state disagrees; the reason is meant for the user to read. */
    @ExceptionHandler(com.bumi.agropastura.service.PhiHoldException.class)
    ProblemDetail phiHold(com.bumi.agropastura.service.PhiHoldException e) {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
        body.setProperty("code", "PHI_HOLD_ACTIVE");
        body.setProperty("phiUntilDate", e.phiUntilDate().toString());
        body.setProperty("treatmentId", e.treatmentId().toString());
        return body;
    }

    @ExceptionHandler(SetupException.class)
    ProblemDetail setupRefused(SetupException e) {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_ENTITY, e.getMessage());
        body.setProperty("code", e.code());
        return body;
    }

    @ExceptionHandler(com.bumi.agropastura.lots.LotInUseException.class)
    ProblemDetail lotInUse(com.bumi.agropastura.lots.LotInUseException e) {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
        body.setProperty("code", "LOT_IN_USE");
        body.setProperty("lotId", e.lotId().toString());
        return body;
    }

    @ExceptionHandler(com.bumi.agropastura.service.NotAPhotoException.class)
    ProblemDetail notAPhoto(com.bumi.agropastura.service.NotAPhotoException e) {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
        body.setProperty("code", "NOT_A_PHOTO");
        return body;
    }

    @ExceptionHandler(com.bumi.agropastura.team.LastOwnerException.class)
    ProblemDetail lastOwner(com.bumi.agropastura.team.LastOwnerException e) {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
        body.setProperty("code", "LAST_OWNER_REQUIRED");
        return body;
    }

    @ExceptionHandler(com.bumi.agropastura.storage.AttachmentStorageException.class)
    ProblemDetail storageFailure(com.bumi.agropastura.storage.AttachmentStorageException e) {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(e.status(), e.getMessage());
        body.setProperty("code", e.code());
        return body;
    }

    @ExceptionHandler(ConflictException.class)
    ProblemDetail conflict(ConflictException e) {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
        body.setProperty("code", e.code());
        return body;
    }
}
