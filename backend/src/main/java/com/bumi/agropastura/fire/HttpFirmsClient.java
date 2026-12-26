package com.bumi.agropastura.fire;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Locale;

/** Errors never carry the URL or the cause: both can hold the map key. */
class HttpFirmsClient implements FirmsClient {

    private final String baseUrl;
    private final String mapKey;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    HttpFirmsClient(String baseUrl, String mapKey) {
        this.baseUrl = baseUrl;
        this.mapKey = mapKey.trim();
    }

    @Override
    public boolean configured() {
        return !mapKey.isEmpty();
    }

    @Override
    public List<Detection> area(String source, double[] bbox, int days) {
        String url = String.format(Locale.ROOT, "%s/api/area/csv/%s/%s/%.5f,%.5f,%.5f,%.5f/%d",
                baseUrl, mapKey, source, bbox[0], bbox[1], bbox[2], bbox[3], days);
        try {
            HttpResponse<String> response = http.send(
                    HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(20)).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new IllegalStateException("FIRMS: HTTP " + response.statusCode());
            }
            return FirmsClient.parse(source, response.body());
        } catch (IOException e) {
            throw new IllegalStateException("FIRMS: " + e.getClass().getSimpleName());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("FIRMS: interrupted");
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("FIRMS: request could not be made or read");
        }
    }
}
