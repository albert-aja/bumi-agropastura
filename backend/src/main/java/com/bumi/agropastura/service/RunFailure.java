package com.bumi.agropastura.service;

/** A run cannot even be attempted (no batch, unknown stage, ...). Recorded as a failed run; no snapshot. */
public class RunFailure extends RuntimeException {
    public RunFailure(String message) {
        super(message);
    }
}
