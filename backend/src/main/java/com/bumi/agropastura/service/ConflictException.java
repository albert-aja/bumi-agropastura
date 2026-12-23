package com.bumi.agropastura.service;

/** A request that contradicts current server state (409). The message is shown to the field user. */
public class ConflictException extends RuntimeException {
    public ConflictException(String message) {
        super(message);
    }
}
