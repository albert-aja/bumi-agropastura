package com.bumi.agropastura.storage;

import java.io.InputStream;
import java.nio.file.Path;
import java.util.Optional;

/** Where finished photos live. Uploads are always staged on local disk first. */
public interface AttachmentStorage {

    /** Stored on each row, so a photo is always read from where it was written. */
    String provider();

    /** Stores the staged file under {@code key}; throws when the store refuses or cannot be reached. */
    void put(String key, Path staged, String contentType);

    /** Empty when there is no such object. */
    Optional<InputStream> open(String key);
}
