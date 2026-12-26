package com.bumi.agropastura.lots;

import java.util.UUID;

/** Refused when trying to void or correct a lot already consumed, transferred, or linked downstream. */
public class LotInUseException extends RuntimeException {

    private final UUID lotId;

    public LotInUseException(UUID lotId) {
        super("lot is already used downstream and cannot be voided or replaced");
        this.lotId = lotId;
    }

    public UUID lotId() {
        return lotId;
    }
}
