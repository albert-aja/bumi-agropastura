package com.bumi.agropastura.service;

/** The key was already used for a request with other content, so that earlier request was recorded. */
public class IdempotencyKeyReusedException extends ConflictException {
    public IdempotencyKeyReusedException() {
        super("idempotency key reused with different payload");
    }
}
