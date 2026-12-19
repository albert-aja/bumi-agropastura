package com.bumi.agropastura.simulator;

/** The ingest endpoint answered with a non-200 status (or could not be reached: status 0). */
public class IngestException extends RuntimeException {
    private final int status;

    public IngestException(int status, String message) {
        super("ingest failed with HTTP " + status + ": " + message);
        this.status = status;
    }

    public IngestException(String message, Throwable cause) {
        super("ingest failed: " + message, cause);
        this.status = 0;
    }

    public int status() {
        return status;
    }
}
