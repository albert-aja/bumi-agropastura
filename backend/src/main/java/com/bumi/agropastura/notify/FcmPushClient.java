package com.bumi.agropastura.notify;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.auth.oauth2.GoogleCredentials;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.FileInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Firebase Cloud Messaging HTTP v1 ({@code POST /v1/projects/{project}/messages:send}). A blank project id or
 * credentials file turns sending off and logs one line at start.
 */
@Slf4j
@Component
class FcmPushClient implements PushClient {

    private static final List<String> SCOPES = List.of("https://www.googleapis.com/auth/firebase.messaging");

    private final String projectId;
    private final GoogleCredentials credentials;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final ObjectMapper json;

    FcmPushClient(@Value("${bumi.push.fcm.project-id:}") String projectId,
                  @Value("${bumi.push.fcm.credentials-file:}") String credentialsFile, ObjectMapper json) {
        this.projectId = projectId == null ? "" : projectId.strip();
        this.json = json;
        String file = credentialsFile == null ? "" : credentialsFile.strip();
        if (this.projectId.isEmpty() || file.isEmpty()) {
            credentials = null;
            log.info("push messages are off: BUMI_FCM_PROJECT or BUMI_FCM_CREDENTIALS is not set");
            return;
        }
        try (FileInputStream in = new FileInputStream(file)) {
            credentials = GoogleCredentials.fromStream(in).createScoped(SCOPES);
        } catch (IOException e) {
            throw new IllegalStateException("could not read the FCM credentials file " + file, e);
        }
    }

    @Override
    public boolean configured() {
        return credentials != null;
    }

    @Override
    public PushResult send(String token, String title, String body, Map<String, String> data) {
        if (!configured()) return PushResult.RETRY;
        try {
            credentials.refreshIfExpired();
            Map<String, Object> message = new LinkedHashMap<>();
            message.put("token", token);
            message.put("notification", Map.of("title", title, "body", body));
            message.put("android", Map.of("priority", "HIGH"));
            message.put("apns", Map.of("headers", Map.of("apns-priority", "10")));
            if (data != null && !data.isEmpty()) message.put("data", data);
            HttpRequest req = HttpRequest.newBuilder(
                            URI.create("https://fcm.googleapis.com/v1/projects/" + projectId + "/messages:send"))
                    .timeout(Duration.ofSeconds(10))
                    .header("Authorization", "Bearer " + credentials.getAccessToken().getTokenValue())
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(Map.of("message", message))))
                    .build();
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
            PushResult result = classify(res.statusCode(), res.body());
            if (result != PushResult.SENT) log.warn("FCM answered {}: {}", res.statusCode(), shorten(res.body()));
            return result;
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        } catch (IOException e) {
            log.warn("FCM send failed: {}", e.toString());
            return PushResult.RETRY;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return PushResult.RETRY;
        }
    }

    /**
     * Maps an FCM answer (https://firebase.google.com/docs/cloud-messaging/error-codes): 404 {@code UNREGISTERED},
     * 403 {@code SENDER_ID_MISMATCH} and 400 "not a valid FCM registration token" mean the token will never work.
     * Everything else (quota, server errors, our own credentials) is worth another try.
     */
    static PushResult classify(int status, String body) {
        if (status >= 200 && status < 300) return PushResult.SENT;
        String b = body == null ? "" : body;
        if (status == 404 || b.contains("UNREGISTERED") || b.contains("SENDER_ID_MISMATCH")) {
            return PushResult.TOKEN_GONE;
        }
        if (status == 400 && b.contains("registration token")) return PushResult.TOKEN_GONE;
        return PushResult.RETRY;
    }

    private static String shorten(String s) {
        if (s == null) return "";
        return s.length() > 300 ? s.substring(0, 300) : s;
    }
}
