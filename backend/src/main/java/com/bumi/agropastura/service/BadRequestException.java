package com.bumi.agropastura.service;

/**
 * A request the server refuses for a reason a client can name (400). Carries a stable
 * {@code UPPER_SNAKE_CASE} refusal code alongside the human-readable message.
 */
public class BadRequestException extends RuntimeException {
    private final String code;

    public BadRequestException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
