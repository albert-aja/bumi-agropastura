package com.bumi.agropastura.storage;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/** Where finished photos live. Uploads are always staged on local disk first. */
public interface AttachmentStorage {

    /** Stored on each row, so a photo is always read from where it was written. */
    String provider();

    /** Stores raw bytes under {@code key}; throws when the store refuses or cannot be reached. */
    void put(String key, byte[] bytes, String contentType);

    /** Stores the staged file under {@code key}; throws when the store refuses or cannot be reached. */
    default void put(String key, Path staged, String contentType) {
        try {
            put(key, Files.readAllBytes(staged), contentType);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Empty when there is no such object. */
    Optional<InputStream> open(String key);

    /** Alias for {@link #open(String)}. */
    default Optional<InputStream> getStream(String key) {
        return open(key);
    }

    /** Deletes {@code key} if present; returns true if an object was removed. */
    boolean delete(String key);

    /** Returns true when {@code key} exists in the store. */
    boolean exists(String key);

    /** Rejects blank keys, leading slashes, backslashes, or path-traversal segments. */
    static String sanitizeKey(String key) {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("storage key must not be blank");
        }
        String normalized = key.strip();
        if (normalized.startsWith("/") || normalized.contains("\\")) {
            throw new IllegalArgumentException("invalid storage key: " + key);
        }
        for (String seg : normalized.split("/", -1)) {
            if (seg.isEmpty() || seg.equals(".") || seg.equals("..")) {
                throw new IllegalArgumentException("invalid storage key segment: " + key);
            }
        }
        return normalized;
    }
}
