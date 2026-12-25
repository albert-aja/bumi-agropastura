package com.bumi.agropastura.storage;

import java.util.Map;
import java.util.Set;

/** The store new uploads go to, and every store rows may already point at. */
public record AttachmentStores(AttachmentStorage active, Map<String, AttachmentStorage> byProvider) {

    public AttachmentStorage of(String provider) {
        AttachmentStorage store = byProvider.get(provider);
        if (store == null) throw new IllegalStateException("attachment storage not configured: " + provider);
        return store;
    }

    public Set<String> providers() {
        return byProvider.keySet();
    }
}
