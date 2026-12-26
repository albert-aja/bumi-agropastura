package com.bumi.agropastura.notify;

import com.bumi.agropastura.notify.PushClient.PushResult;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FcmPushClientTest {

    @Test
    void answersFromFirebaseAreSorted() {
        assertEquals(PushResult.SENT, FcmPushClient.classify(200, "{\"name\":\"projects/p/messages/1\"}"));
        assertEquals(PushResult.TOKEN_GONE, FcmPushClient.classify(404,
                "{\"error\":{\"code\":404,\"status\":\"NOT_FOUND\",\"details\":[{\"errorCode\":\"UNREGISTERED\"}]}}"));
        assertEquals(PushResult.TOKEN_GONE, FcmPushClient.classify(400,
                "{\"error\":{\"message\":\"The registration token is not a valid FCM registration token\"}}"));
        assertEquals(PushResult.TOKEN_GONE, FcmPushClient.classify(403,
                "{\"error\":{\"details\":[{\"errorCode\":\"SENDER_ID_MISMATCH\"}]}}"));
        assertEquals(PushResult.RETRY, FcmPushClient.classify(403, "{\"error\":{\"status\":\"PERMISSION_DENIED\"}}"));
        assertEquals(PushResult.RETRY, FcmPushClient.classify(429, "{\"error\":{\"status\":\"RESOURCE_EXHAUSTED\"}}"));
        assertEquals(PushResult.RETRY, FcmPushClient.classify(503, null));
    }
}
