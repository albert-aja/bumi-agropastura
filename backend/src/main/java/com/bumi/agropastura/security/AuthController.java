package com.bumi.agropastura.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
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
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.OptionalInt;
import java.util.regex.Pattern;

/**
 * Proxies email/password and SMS code sign-in, token refresh, and sign-out to Supabase Auth
 * so clients never hold Supabase URLs or keys. Phone numbers, codes and tokens are never logged.
 */
@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private static final Logger log = LoggerFactory.getLogger(AuthController.class);
    private static final Duration TIMEOUT = Duration.ofSeconds(10);

    /** Accepted calls per {@link OtpThrottle#WINDOW}. */
    static final int REQUESTS_PER_PHONE = 3;
    static final int REQUESTS_PER_IP = 10;
    static final int DEFAULT_GLOBAL_OTP_REQUESTS = 100;
    static final int VERIFIES_PER_PHONE_PER_IP = 5;
    static final int VERIFIES_PER_PHONE = 25;
    static final int VERIFIES_PER_IP = 20;

    private static final Pattern E164 = Pattern.compile("\\+[1-9]\\d{7,14}");
    private static final Pattern CODE = Pattern.compile("\\d{6}");

    private final SecurityProperties props;
    private final ObjectMapper json;
    private final HttpClient http;
    private final OtpThrottle throttle;
    private final int otpGlobalPerWindow;

    @Autowired
    public AuthController(
            SecurityProperties props,
            ObjectMapper json,
            @Value("${bumi.security.otp-global-per-window:" + DEFAULT_GLOBAL_OTP_REQUESTS + "}") int otpGlobalPerWindow) {
        this(props, json, Clock.systemUTC(), otpGlobalPerWindow);
    }

    public AuthController(SecurityProperties props, ObjectMapper json) {
        this(props, json, Clock.systemUTC(), DEFAULT_GLOBAL_OTP_REQUESTS);
    }

    AuthController(SecurityProperties props, ObjectMapper json, Clock clock) {
        this(props, json, clock, DEFAULT_GLOBAL_OTP_REQUESTS);
    }

    AuthController(SecurityProperties props, ObjectMapper json, Clock clock, int otpGlobalPerWindow) {
        this.throttle = new OtpThrottle(clock);
        this.props = props;
        this.json = json;
        this.otpGlobalPerWindow = otpGlobalPerWindow;
        this.http = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();
    }

    public record LoginRequest(String email, String password) {}
    public record RefreshRequest(String refreshToken) {}
    public record AuthSessionResponse(String accessToken, String refreshToken, long expiresIn, String userId) {}
    public record OtpRequest(String phone) {}
    public record OtpVerifyRequest(String phone, String token) {}
    public record OtpAccepted(String status) {}

    private static final int LOGIN_PER_IP = 30;
    private static final int LOGIN_PER_EMAIL = 10;
    private static final int REFRESH_PER_IP = 60;

    @PostMapping("/login")
    public ResponseEntity<?> login(@RequestBody LoginRequest req, HttpServletRequest request) {
        if (req == null || isBlank(req.email()) || isBlank(req.password())) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(Map.of("error", "email_and_password_required"));
        }
        String emailKey = req.email().trim().toLowerCase(java.util.Locale.ROOT);
        String ip = clientIp(request);
        OptionalInt wait = throttle.tryTake("login:ip:" + ip, LOGIN_PER_IP);
        if (wait.isEmpty()) wait = throttle.tryTake("login:email:" + emailKey, LOGIN_PER_EMAIL);
        if (wait.isPresent()) return tooMany(wait.getAsInt());
        return proxyToken("password", Map.of(
                "email", req.email().trim(),
                "password", req.password()));
    }

    /**
     * Asks Supabase to text a sign-in code. The answer is the same whether or not the number has an
     * account, and is given without waiting for Supabase, so neither the status nor the timing tells.
     * {@code create_user: false}: only existing accounts can sign in.
     */
    @PostMapping("/otp/request")
    public ResponseEntity<?> requestOtp(@RequestBody(required = false) OtpRequest req, HttpServletRequest request) {
        if (!isConfigured()) return notConfigured();
        String phone = normalizePhone(req == null ? null : req.phone());
        if (phone == null) return invalid("phone must be a number in international format, such as +628123456789");
        OptionalInt wait = take("request", request, phone, REQUESTS_PER_IP, REQUESTS_PER_PHONE);
        if (wait.isPresent()) return tooMany(wait.getAsInt());
        if (otpGlobalPerWindow > 0) {
            OptionalInt globalWait = throttle.tryTake("request:global", otpGlobalPerWindow);
            if (globalWait.isPresent()) return tooMany(globalWait.getAsInt(), "OTP_GLOBAL_RATE_LIMITED");
        }
        try {
            http.sendAsync(authPost("/auth/v1/otp", Map.of("phone", phone, "create_user", false)),
                            HttpResponse.BodyHandlers.discarding())
                    .whenComplete((res, e) -> {
                        if (e != null) log.warn("SMS code request did not reach the auth server: {}", e.getClass().getSimpleName());
                        else if (res.statusCode() >= 300) log.info("SMS code request answered {}", res.statusCode());
                    });
        } catch (IOException e) {
            return upstream("auth_upstream_unreachable");
        }
        return ResponseEntity.accepted().body(new OtpAccepted("accepted"));
    }

    @PostMapping("/otp/verify")
    public ResponseEntity<?> verifyOtp(@RequestBody(required = false) OtpVerifyRequest req, HttpServletRequest request) {
        if (!isConfigured()) return notConfigured();
        String phone = normalizePhone(req == null ? null : req.phone());
        if (phone == null) return invalid("phone must be a number in international format, such as +628123456789");
        String code = req.token() == null ? "" : req.token().trim();
        if (!CODE.matcher(code).matches()) return invalid("token must be 6 digits");
        OptionalInt wait = takeVerify(request, phone);
        if (wait.isPresent()) return tooMany(wait.getAsInt());
        try {
            HttpResponse<String> res = http.send(
                    authPost("/auth/v1/verify", Map.of("type", "sms", "phone", phone, "token", code)),
                    HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() >= 200 && res.statusCode() < 300) return session(res.body());
            if (res.statusCode() == 429) return tooMany(60);
            if (res.statusCode() < 500) {
                return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "invalid_code"));
            }
            return upstream("auth_upstream_error");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return upstream("auth_upstream_unreachable");
        } catch (IOException e) {
            return upstream("auth_upstream_unreachable");
        }
    }

    /** E.164 with the usual separators removed; a leading 0 or 62 is read as Indonesia. Null when unusable. */
    static String normalizePhone(String raw) {
        if (raw == null) return null;
        String s = raw.replaceAll("[\\s().-]", "");
        if (s.startsWith("00")) s = "+" + s.substring(2);
        else if (s.startsWith("0")) s = "+62" + s.substring(1);
        else if (s.startsWith("62")) s = "+" + s;
        if (s.startsWith("+620")) s = "+62" + s.substring(4);
        return E164.matcher(s).matches() ? s : null;
    }

    private static String clientIp(HttpServletRequest request) {
        return request == null || request.getRemoteAddr() == null ? "unknown" : request.getRemoteAddr();
    }

    private OptionalInt take(String route, HttpServletRequest request, String phone, int perIp, int perPhone) {
        OptionalInt wait = throttle.tryTake(route + ":ip:" + clientIp(request), perIp);
        return wait.isPresent() ? wait : throttle.tryTake(route + ":phone:" + phone, perPhone);
    }

    private OptionalInt takeVerify(HttpServletRequest request, String phone) {
        String ip = clientIp(request);
        OptionalInt wait = throttle.tryTake("verify:ip:" + ip, VERIFIES_PER_IP);
        if (wait.isPresent()) return wait;
        wait = throttle.tryTake("verify:ip_phone:" + ip + ":" + phone, VERIFIES_PER_PHONE_PER_IP);
        if (wait.isPresent()) return wait;
        return throttle.tryTake("verify:phone:" + phone, VERIFIES_PER_PHONE);
    }

    @PostMapping("/refresh")
    public ResponseEntity<?> refresh(@RequestBody RefreshRequest req, HttpServletRequest request) {
        if (req == null || isBlank(req.refreshToken())) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(Map.of("error", "refresh_token_required"));
        }
        String ip = clientIp(request);
        OptionalInt wait = throttle.tryTake("refresh:ip:" + ip, REFRESH_PER_IP);
        if (wait.isPresent()) return tooMany(wait.getAsInt());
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
        if (!isConfigured()) return notConfigured();
        try {
            HttpResponse<String> res = http.send(authPost("/auth/v1/token?grant_type=" + grantType, payload),
                    HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() >= 200 && res.statusCode() < 300) return session(res.body());
            if (res.statusCode() == 429) {
                ProblemDetail body = ProblemDetail.forStatusAndDetail(
                        HttpStatus.TOO_MANY_REQUESTS, "Rate limit exceeded; please retry shortly");
                body.setProperty("code", "RATE_LIMITED");
                return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                        .header(HttpHeaders.RETRY_AFTER, "60")
                        .body(body);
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

    private HttpRequest authPost(String path, Map<String, ?> payload) throws IOException {
        return HttpRequest.newBuilder()
                .uri(URI.create(baseUrl() + path))
                .timeout(TIMEOUT)
                .header("apikey", props.supabaseAnonKey())
                .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(payload)))
                .build();
    }

    private ResponseEntity<?> session(String body) throws IOException {
        JsonNode root = json.readTree(body);
        String accessToken = root.path("access_token").asText("");
        String userId = root.path("user").path("id").asText("");
        if (accessToken.isBlank() || userId.isBlank()) return upstream("invalid_auth_response");
        return ResponseEntity.ok(new AuthSessionResponse(accessToken, root.path("refresh_token").asText(""),
                root.path("expires_in").asLong(3600), userId));
    }

    private static ResponseEntity<?> upstream(String error) {
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(Map.of("error", error));
    }

    private static ResponseEntity<?> notConfigured() {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of("error", "auth_proxy_not_configured"));
    }

    private static ResponseEntity<?> invalid(String detail) {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_ENTITY, detail);
        body.setProperty("code", "VALIDATION_ERROR");
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY).body(body);
    }

    private static ResponseEntity<?> tooMany(int retryAfter) {
        return tooMany(retryAfter, "TOO_MANY_REQUESTS");
    }

    private static ResponseEntity<?> tooMany(int retryAfter, String code) {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(HttpStatus.TOO_MANY_REQUESTS,
                "Rate limit exceeded; retry after " + retryAfter + "s");
        body.setProperty("code", code);
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, Integer.toString(retryAfter))
                .body(body);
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
