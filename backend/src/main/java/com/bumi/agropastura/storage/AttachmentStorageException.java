package com.bumi.agropastura.storage;

import org.springframework.http.HttpStatus;

/**
 * Thrown when an upstream attachment store (Supabase Storage / S3) fails.
 * Carries an HTTP status and stable {@code UPPER_SNAKE_CASE} error code so
 * {@code ApiExceptionHandler} never leaks raw 500 stack traces or misleading 400s.
 */
public class AttachmentStorageException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    public AttachmentStorageException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public AttachmentStorageException(HttpStatus status, String code, String message, Throwable cause) {
        super(message, cause);
        this.status = status;
        this.code = code;
    }

    public HttpStatus status() {
        return status;
    }

    public String code() {
        return code;
    }

    public static AttachmentStorageException unavailable(String message, Throwable cause) {
        return new AttachmentStorageException(HttpStatus.SERVICE_UNAVAILABLE, "STORAGE_UNAVAILABLE", message, cause);
    }

    public static AttachmentStorageException upstreamError(String message, Throwable cause) {
        return new AttachmentStorageException(HttpStatus.BAD_GATEWAY, "STORAGE_ERROR", message, cause);
    }

    public static AttachmentStorageException notFound(String message) {
        return new AttachmentStorageException(HttpStatus.NOT_FOUND, "ATTACHMENT_NOT_FOUND", message);
    }
}
