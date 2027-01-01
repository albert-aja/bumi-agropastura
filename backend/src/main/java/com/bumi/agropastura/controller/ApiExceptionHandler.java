package com.bumi.agropastura.controller;

import com.bumi.agropastura.service.UnregisteredModuleVersionException;
import com.bumi.agropastura.service.ConflictException;
import com.bumi.agropastura.service.IdempotencyKeyReusedException;
import com.bumi.agropastura.setup.SetupException;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponse;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

import java.util.stream.Collectors;

@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(IllegalArgumentException.class)
    ProblemDetail badRequest(IllegalArgumentException e) {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
        body.setProperty("code", "BAD_REQUEST");
        return body;
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ProblemDetail methodArgumentNotValid(MethodArgumentNotValidException e) {
        String detail = e.getBindingResult().getFieldErrors().stream()
                .map(fe -> fe.getField() + ": " + (fe.getDefaultMessage() == null ? "invalid" : fe.getDefaultMessage()))
                .collect(Collectors.joining("; "));
        if (detail.isBlank()) {
            detail = "Validation failed";
        }
        ProblemDetail body = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, detail);
        body.setProperty("code", "VALIDATION_ERROR");
        return body;
    }

    @ExceptionHandler(ConstraintViolationException.class)
    ProblemDetail constraintViolation(ConstraintViolationException e) {
        String detail = e.getConstraintViolations().stream()
                .map(cv -> cv.getPropertyPath() + ": " + cv.getMessage())
                .collect(Collectors.joining("; "));
        if (detail.isBlank()) {
            detail = "Validation failed";
        }
        ProblemDetail body = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, detail);
        body.setProperty("code", "VALIDATION_ERROR");
        return body;
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    ProblemDetail handlerMethodValidation(HandlerMethodValidationException e) {
        String detail = e.getAllErrors().stream()
                .map(err -> err.getDefaultMessage() == null ? "invalid" : err.getDefaultMessage())
                .collect(Collectors.joining("; "));
        if (detail.isBlank()) {
            detail = "Validation failed";
        }
        ProblemDetail body = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, detail);
        body.setProperty("code", "VALIDATION_ERROR");
        return body;
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    ProblemDetail missingParam(MissingServletRequestParameterException e) {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST, "Missing required parameter: " + e.getParameterName());
        body.setProperty("code", "VALIDATION_ERROR");
        return body;
    }

    @ExceptionHandler(MissingRequestHeaderException.class)
    ProblemDetail missingHeader(MissingRequestHeaderException e) {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST, "Missing required header: " + e.getHeaderName());
        body.setProperty("code", "VALIDATION_ERROR");
        return body;
    }

    @ExceptionHandler(com.bumi.agropastura.service.BadRequestException.class)
    ProblemDetail refused(com.bumi.agropastura.service.BadRequestException e) {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
        body.setProperty("code", e.code());
        return body;
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ProblemDetail typeMismatch(MethodArgumentTypeMismatchException e) {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST, "Invalid value for parameter: " + e.getName());
        body.setProperty("code", "VALIDATION_ERROR");
        return body;
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ProblemDetail unreadableBody(HttpMessageNotReadableException e) {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Malformed request body");
        body.setProperty("code", "VALIDATION_ERROR");
        return body;
    }

    @ExceptionHandler(ResponseStatusException.class)
    ProblemDetail responseStatus(ResponseStatusException e) {
        HttpStatusCode statusCode = e.getStatusCode();
        HttpStatus resolved = HttpStatus.resolve(statusCode.value());
        String detail = e.getReason();
        if (detail == null || detail.isBlank()) {
            detail = resolved != null ? resolved.getReasonPhrase() : "Request failed";
        }
        if (statusCode.is5xxServerError()) log.error("Request failed with {}", statusCode.value(), e);
        ProblemDetail body = ProblemDetail.forStatusAndDetail(statusCode, detail);
        body.setProperty("code", codeForStatus(statusCode));
        return body;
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
        log.warn("Database constraint violated", e);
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
        if (e.status().is5xxServerError()) log.error("Attachment storage failed", e);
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

    @ExceptionHandler(org.springframework.security.access.AccessDeniedException.class)
    ProblemDetail accessDenied(org.springframework.security.access.AccessDeniedException e) {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, "access denied");
        body.setProperty("code", "FORBIDDEN");
        return body;
    }

    @ExceptionHandler(org.springframework.security.core.AuthenticationException.class)
    ProblemDetail unauthenticated(org.springframework.security.core.AuthenticationException e) {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, "unauthorized");
        body.setProperty("code", "UNAUTHORIZED");
        return body;
    }

    @ExceptionHandler(Exception.class)
    ProblemDetail unexpected(Exception e) {
        // Spring's own refusals (unknown URL, wrong method or content type) keep their status.
        if (e instanceof ErrorResponse refusal) {
            HttpStatusCode status = refusal.getStatusCode();
            if (status.is5xxServerError()) log.error("Request failed with {}", status.value(), e);
            HttpStatus known = HttpStatus.resolve(status.value());
            ProblemDetail body = ProblemDetail.forStatusAndDetail(
                    status, known != null ? known.getReasonPhrase() : "Request failed");
            body.setProperty("code", codeForStatus(status));
            return body;
        }
        log.error("Unhandled exception", e);
        ProblemDetail body = ProblemDetail.forStatusAndDetail(
                HttpStatus.INTERNAL_SERVER_ERROR, "An unexpected error occurred.");
        body.setProperty("code", "INTERNAL_ERROR");
        return body;
    }

    private static String codeForStatus(HttpStatusCode statusCode) {
        return switch (statusCode.value()) {
            case 400 -> "BAD_REQUEST";
            case 401 -> "UNAUTHORIZED";
            case 403 -> "FORBIDDEN";
            case 404 -> "NOT_FOUND";
            case 409 -> "CONFLICT";
            case 422 -> "VALIDATION_ERROR";
            default -> statusCode.is5xxServerError() ? "INTERNAL_ERROR" : "HTTP_" + statusCode.value();
        };
    }
}
