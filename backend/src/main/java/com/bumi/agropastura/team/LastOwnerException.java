package com.bumi.agropastura.team;

/** Raised when an operation would demote or deactivate the last active owner of an organization. */
public class LastOwnerException extends RuntimeException {
    public LastOwnerException() {
        super("organization must retain at least one active owner");
    }
}
