package com.bumi.agropastura.iot.ingest;

import org.springframework.http.HttpStatus;

/** Device authentication failure; the message is the only detail returned, so it must not reveal which check failed. */
public class DeviceAuthException extends RuntimeException {
    private final HttpStatus status;

    public DeviceAuthException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus status() {
        return status;
    }
}
