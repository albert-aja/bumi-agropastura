package com.bumi.agropastura.setup;

/** Domain refusal during setup; carries a stable code mapped to HTTP 422 and translated by clients. */
public class SetupException extends RuntimeException {

    private final String code;

    public SetupException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
