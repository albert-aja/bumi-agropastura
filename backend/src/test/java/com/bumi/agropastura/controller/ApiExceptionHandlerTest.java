package com.bumi.agropastura.controller;

import com.bumi.agropastura.service.ConflictException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;

class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    void conflictHandlersAlwaysEmitMachineReadableCode() {
        ProblemDetail explicit = handler.conflict(new ConflictException("LOT_HELD", "lot is quarantined"));
        assertEquals(409, explicit.getStatus());
        assertEquals("LOT_HELD", explicit.getProperties().get("code"));
        assertEquals("lot is quarantined", explicit.getDetail());

        ProblemDetail prefixed = handler.conflict(
                new ConflictException("HALAL_ESTATE_PORCINE_FORBIDDEN: porcine livestock forbidden"));
        assertEquals("HALAL_ESTATE_PORCINE_FORBIDDEN", prefixed.getProperties().get("code"));
        assertEquals("porcine livestock forbidden", prefixed.getDetail());

        ProblemDetail inferred = handler.conflict(new ConflictException("not enough left in this lot"));
        assertEquals("INSUFFICIENT_STOCK", inferred.getProperties().get("code"));

        ProblemDetail fallback = handler.conflict(new ConflictException("unexpected state mismatch"));
        assertEquals("CONFLICT", fallback.getProperties().get("code"));
    }

    @Test
    void duplicateAndIntegrityHandlersEmitStandardCodes() {
        ProblemDetail dup = handler.duplicate(new DuplicateKeyException("dup"));
        assertEquals(409, dup.getStatus());
        assertEquals("DUPLICATE_CODE", dup.getProperties().get("code"));

        ProblemDetail integrity = handler.integrity(new DataIntegrityViolationException("chk"));
        assertEquals(422, integrity.getStatus());
        assertEquals("VALIDATION_ERROR", integrity.getProperties().get("code"));
    }

    @Test
    void responseStatusAndValidationAndUnexpectedEmitReasonAndCode() {
        ProblemDetail rse = handler.responseStatus(
                new ResponseStatusException(HttpStatus.CONFLICT, "Lot code already exists on this farm"));
        assertEquals(409, rse.getStatus());
        assertEquals("CONFLICT", rse.getProperties().get("code"));
        assertEquals("Lot code already exists on this farm", rse.getDetail());

        ProblemDetail missing = handler.missingParam(new MissingServletRequestParameterException("farmId", "UUID"));
        assertEquals(400, missing.getStatus());
        assertEquals("VALIDATION_ERROR", missing.getProperties().get("code"));
        assertTrue(missing.getDetail().contains("farmId"));

        ProblemDetail badArg = handler.badRequest(new IllegalArgumentException("invalid range"));
        assertEquals(400, badArg.getStatus());
        assertEquals("BAD_REQUEST", badArg.getProperties().get("code"));
        assertEquals("invalid range", badArg.getDetail());

        ProblemDetail boom = handler.unexpected(new RuntimeException("secret SQL password"));
        assertEquals(500, boom.getStatus());
        assertEquals("INTERNAL_ERROR", boom.getProperties().get("code"));
        assertFalse(boom.getDetail().contains("secret SQL password"));
    }
}

