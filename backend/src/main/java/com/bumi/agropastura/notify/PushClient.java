package com.bumi.agropastura.notify;

import java.util.Map;

/** Sends one push message to one phone. Firebase Cloud Messaging in production, a fake in tests. */
public interface PushClient {

    enum PushResult { SENT, RETRY, TOKEN_GONE }

    /** False when no provider is set up: messages stay pending until they expire. */
    boolean configured();

    PushResult send(String token, String title, String body, Map<String, String> data);
}
