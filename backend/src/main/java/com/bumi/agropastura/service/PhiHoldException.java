package com.bumi.agropastura.service;

import java.time.LocalDate;
import java.util.UUID;

/** A harvest inside a pre-harvest interval, entered by someone who can still stop. */
public class PhiHoldException extends ConflictException {

    private final LocalDate phiUntilDate;
    private final UUID treatmentId;

    public PhiHoldException(LocalDate phiUntilDate, UUID treatmentId) {
        super("pre-harvest interval: no harvest on or before " + phiUntilDate);
        this.phiUntilDate = phiUntilDate;
        this.treatmentId = treatmentId;
    }

    public LocalDate phiUntilDate() {
        return phiUntilDate;
    }

    public UUID treatmentId() {
        return treatmentId;
    }
}
