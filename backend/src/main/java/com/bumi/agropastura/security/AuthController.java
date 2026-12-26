package com.bumi.agropastura.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

/**
 * Proxies email/password sign-in, token refresh, and sign-out to Supabase Auth
 * so mobile clients never hold Supabase URLs or keys.
 */
@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private static final Duration TIMEOUT = Duration.ofSeconds(10);

    private final SecurityProperties props;
    private final ObjectMapper json;
    private final HttpClient http;

    public AuthController(SecurityProperties props, ObjectMapper json) {
        this.props = props;
        this.json = json;
        this.http = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();
    }

    public record LoginRequest(String email, String password) {}
    public record RefreshRequest(String refreshToken) {}
    public record AuthSessionResponse(String accessToken, String refreshToken, long expiresIn, String userId) {}

    @PostMapping("/login")
    public ResponseEntity<?> login(@RequestBody LoginRequest req) {
        if (req == null || isBlank(req.email()) || isBlank(req.password())) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(Map.of("error", "email_and_password_required"));
        }
        return proxyToken("password", Map.of(
                "email", req.email().trim(),
                "password", req.password()));
    }

    @PostMapping("/refresh")
    public ResponseEntity<?> refresh(@RequestBody RefreshRequest req) {
        if (req == null || isBlank(req.refreshToken())) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(Map.of("error", "refresh_token_required"));
        }
        return proxyToken("refresh_token", Map.of("refresh_token", req.refreshToken().trim()));
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authHeader) {
        if (isConfigured() && authHeader != null && authHeader.startsWith("Bearer ")) {
            try {
                HttpRequest req = HttpRequest.newBuilder()
                        .uri(URI.create(baseUrl() + "/auth/v1/logout"))
                        .timeout(TIMEOUT)
                        .header("apikey", props.supabaseAnonKey())
                        .header(HttpHeaders.AUTHORIZATION, authHeader)
                        .POST(HttpRequest.BodyPublishers.noBody())
                        .build();
                http.send(req, HttpResponse.BodyHandlers.discarding());
            } catch (Exception ignored) {
                // Best effort: client still clears its local tokens.
            }
        }
        return ResponseEntity.noContent().build();
    }

    private ResponseEntity<?> proxyToken(String grantType, Map<String, String> payload) {
        if (!isConfigured()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("error", "auth_proxy_not_configured"));
        }
        try {
            String body = json.writeValueAsString(payload);
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl() + "/auth/v1/token?grant_type=" + grantType))
                    .timeout(TIMEOUT)
                    .header("apikey", props.supabaseAnonKey())
                    .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() >= 200 && res.statusCode() < 300) {
                JsonNode root = json.readTree(res.body());
                String accessToken = root.path("access_token").asText("");
                String refreshToken = root.path("refresh_token").asText("");
                long expiresIn = root.path("expires_in").asLong(3600);
                String userId = root.path("user").path("id").asText("");
                if (accessToken.isBlank() || userId.isBlank()) {
                    return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                            .body(Map.of("error", "invalid_auth_response"));
                }
                return ResponseEntity.ok(new AuthSessionResponse(accessToken, refreshToken, expiresIn, userId));
            }
            if (res.statusCode() == 400 || res.statusCode() == 401 || res.statusCode() == 422) {
                return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                        .body(Map.of("error", "invalid_credentials"));
            }
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                    .body(Map.of("error", "auth_upstream_error"));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                    .body(Map.of("error", "auth_upstream_unreachable"));
        } catch (IOException e) {
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                    .body(Map.of("error", "auth_upstream_unreachable"));
        }
    }

    private boolean isConfigured() {
        return !isBlank(props.supabaseUrl()) && !isBlank(props.supabaseAnonKey());
    }

    private String baseUrl() {
        String u = props.supabaseUrl().trim();
        return u.endsWith("/") ? u.substring(0, u.length() - 1) : u;
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
