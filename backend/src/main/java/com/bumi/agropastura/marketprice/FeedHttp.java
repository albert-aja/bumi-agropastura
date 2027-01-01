package com.bumi.agropastura.marketprice;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/** Shared HTTP plumbing of the price feeds. Errors carry only a status or exception name. */
class FeedHttp {

    private static final String USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36"
            + " (KHTML, like Gecko) Chrome/140.0 Safari/537.36";

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    private final ObjectMapper json = new ObjectMapper();
    private final Duration readTimeout;

    FeedHttp(Duration readTimeout) {
        this.readTimeout = readTimeout;
    }

    static class HttpStatusException extends IllegalStateException {
        final int status;

        HttpStatusException(int status) {
            super("HTTP " + status);
            this.status = status;
        }
    }

    JsonNode send(HttpRequest.Builder request, String referer) {
        try {
            HttpResponse<String> response = http.send(request
                            .timeout(readTimeout)
                            .header("User-Agent", USER_AGENT)
                            .header("Referer", referer)
                            .header("Accept", "application/json")
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) throw new HttpStatusException(response.statusCode());
            return json.readTree(response.body());
        } catch (IOException e) {
            throw new IllegalStateException(e.getClass().getSimpleName());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted");
        }
    }
}
