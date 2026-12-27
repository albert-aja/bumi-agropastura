package com.bumi.agropastura.service;

/** Thrown when an uploaded file fails photo signature or dimension validation. */
public class NotAPhotoException extends RuntimeException {
    public NotAPhotoException(String message) {
        super(message);
    }
}
