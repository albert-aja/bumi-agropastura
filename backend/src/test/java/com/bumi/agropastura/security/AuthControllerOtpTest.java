package com.bumi.agropastura.security;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class AuthControllerOtpTest {

    private static final String PHONE = "+628123456789";
    private static final ObjectMapper JSON = new ObjectMapper();

    private final BlockingQueue<String> sent = new LinkedBlockingQueue<>();
    private final MovableClock clock = new MovableClock();
    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();
    private HttpServer server;
    private volatile int upstreamStatus = 200;
    private volatile String upstreamBody = "{}";

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(0), 0);
        server.createContext("/auth/v1/", ex -> {
            sent.add(ex.getRequestURI().getPath() + " "
                    + new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] out = upstreamBody.getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(upstreamStatus, out.length);
            ex.getResponseBody().write(out);
            ex.close();
        });
        server.start();
        logs.start();
        ((Logger) LoggerFactory.getLogger(AuthController.class)).addAppender(logs);
    }

    @AfterEach
    void stop() {
        server.stop(0);
        ((Logger) LoggerFactory.getLogger(AuthController.class)).detachAppender(logs);
    }

    private AuthController controller(String url, String key) {
        return new AuthController(new SecurityProperties(null, "secret", List.of(), null, url, key), JSON, clock);
    }

    private AuthController controller() {
        return controller("http://127.0.0.1:" + server.getAddress().getPort(), "anon-key");
    }

    private static MockHttpServletRequest from(String ip) {
        MockHttpServletRequest r = new MockHttpServletRequest();
        r.setRemoteAddr(ip);
        return r;
    }

    private static ResponseEntity<?> request(AuthController c, String phone, String ip) {
        return c.requestOtp(new AuthController.OtpRequest(phone), from(ip));
    }

    private static ResponseEntity<?> verify(AuthController c, String phone, String code, String ip) {
        return c.verifyOtp(new AuthController.OtpVerifyRequest(phone, code), from(ip));
    }

    private JsonNode upstreamPayload(String path) throws Exception {
        String line = sent.poll(5, TimeUnit.SECONDS);
        assertNotNull(line, "nothing reached the auth server");
        assertEquals(path, line.substring(0, line.indexOf(' ')));
        return JSON.readTree(line.substring(line.indexOf(' ') + 1));
    }

    @Test
    void failsClosedWhenSupabaseIsNotConfigured() {
        for (AuthController c : List.of(controller("", "key"), controller("http://x", ""))) {
            assertEquals(HttpStatus.SERVICE_UNAVAILABLE, request(c, PHONE, "1.1.1.1").getStatusCode());
            assertEquals(HttpStatus.SERVICE_UNAVAILABLE, verify(c, PHONE, "123456", "1.1.1.1").getStatusCode());
        }
    }

    @Test
    void normalizesPhoneNumbers() {
        assertEquals(PHONE, AuthController.normalizePhone("0812-3456-789"));
        assertEquals(PHONE, AuthController.normalizePhone("62 812 3456 789"));
        assertEquals(PHONE, AuthController.normalizePhone("+62 (0)812.3456.789"));
        assertEquals(PHONE, AuthController.normalizePhone("00628123456789"));
        for (String bad : new String[]{null, "", "812345", "+62abc123456", "+1234567", "+1234567890123456"}) {
            assertNull(AuthController.normalizePhone(bad), bad);
        }
    }

    @Test
    void rejectsBadInputWithoutCallingSupabase() {
        AuthController c = controller();
        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, request(c, "hello", "1.1.1.1").getStatusCode());
        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, verify(c, PHONE, "12345", "1.1.1.1").getStatusCode());
        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, verify(c, PHONE, "abcdef", "1.1.1.1").getStatusCode());
        assertEquals(0, sent.size());
    }

    @Test
    void requestNeverCreatesAccountsAndAnswersTheSameForUnknownNumbers() throws Exception {
        AuthController c = controller();
        assertEquals(HttpStatus.ACCEPTED, request(c, "08123456789", "1.1.1.1").getStatusCode());
        JsonNode body = upstreamPayload("/auth/v1/otp");
        assertEquals(PHONE, body.path("phone").asText());
        assertFalse(body.path("create_user").asBoolean(true));

        upstreamStatus = 422;
        upstreamBody = "{\"msg\":\"Signups not allowed for otp\"}";
        ResponseEntity<?> unknown = request(c, "+628999999999", "1.1.1.1");
        assertEquals(HttpStatus.ACCEPTED, unknown.getStatusCode());
        assertEquals(new AuthController.OtpAccepted("accepted"), unknown.getBody());
    }

    @Test
    void verifyReturnsTheLoginSessionShape() throws Exception {
        upstreamBody = "{\"access_token\":\"jwt-9\",\"refresh_token\":\"ref-9\",\"expires_in\":3600,\"user\":{\"id\":\"u-9\"}}";
        ResponseEntity<?> res = verify(controller(), PHONE, "123456", "1.1.1.1");
        var session = assertInstanceOf(AuthController.AuthSessionResponse.class, res.getBody());
        assertEquals(new AuthController.AuthSessionResponse("jwt-9", "ref-9", 3600, "u-9"), session);
        JsonNode body = upstreamPayload("/auth/v1/verify");
        assertEquals("sms", body.path("type").asText());
        assertEquals("123456", body.path("token").asText());
    }

    @Test
    void wrongCodeIs401() {
        upstreamStatus = 403;
        assertEquals(HttpStatus.UNAUTHORIZED, verify(controller(), PHONE, "000000", "1.1.1.1").getStatusCode());
    }

    @Test
    void limitsRequestsPerPhoneAndPerAddress() {
        AuthController c = controller();
        for (int i = 0; i < AuthController.REQUESTS_PER_PHONE; i++) {
            assertEquals(HttpStatus.ACCEPTED, request(c, PHONE, "10.0.0." + i).getStatusCode());
        }
        ResponseEntity<?> blocked = request(c, "0812 3456 789", "10.0.0.99");
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, blocked.getStatusCode());
        assertEquals("900", blocked.getHeaders().getFirst("Retry-After"));

        clock.now = clock.now.plus(Duration.ofMinutes(15));
        assertEquals(HttpStatus.ACCEPTED, request(c, PHONE, "10.0.0.99").getStatusCode());

        for (int i = 0; i < AuthController.REQUESTS_PER_IP; i++) {
            assertEquals(HttpStatus.ACCEPTED, request(c, "+62811000000" + i, "2.2.2.2").getStatusCode());
        }
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, request(c, "+628119999999", "2.2.2.2").getStatusCode());
    }

    @Test
    void limitsCodeGuesses() {
        upstreamStatus = 403;
        AuthController c = controller();
        for (int i = 0; i < AuthController.VERIFIES_PER_PHONE; i++) {
            assertEquals(HttpStatus.UNAUTHORIZED, verify(c, PHONE, "000000", "3.3.3." + i).getStatusCode());
        }
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, verify(c, PHONE, "000000", "3.3.3.99").getStatusCode());
        for (int i = 0; i < AuthController.VERIFIES_PER_IP; i++) {
            verify(c, "+62811100" + (1000 + i), "000000", "4.4.4.4");
        }
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, verify(c, "+628119999999", "000000", "4.4.4.4").getStatusCode());
    }

    @Test
    void singleAttackerIpCannotLockOutAnotherCallersPhone() {
        upstreamStatus = 403;
        AuthController c = controller();
        for (int i = 0; i < AuthController.VERIFIES_PER_PHONE_PER_IP; i++) {
            assertEquals(HttpStatus.UNAUTHORIZED, verify(c, PHONE, "000000", "5.5.5.1").getStatusCode());
        }
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, verify(c, PHONE, "000000", "5.5.5.1").getStatusCode());

        // Legitimate user from a different IP can still verify the same phone number.
        upstreamStatus = 200;
        upstreamBody = "{\"access_token\":\"jwt-ok\",\"refresh_token\":\"ref-ok\",\"expires_in\":3600,\"user\":{\"id\":\"u-ok\"}}";
        assertEquals(HttpStatus.OK, verify(c, PHONE, "123456", "5.5.5.2").getStatusCode());
    }

    @Test
    void enforcesGlobalSmsRequestCap() {
        AuthController c = new AuthController(
                new SecurityProperties(null, "secret", List.of(), null,
                        "http://127.0.0.1:" + server.getAddress().getPort(), "anon-key"),
                JSON, clock, 2);
        assertEquals(HttpStatus.ACCEPTED, request(c, "+628110000001", "6.6.6.1").getStatusCode());
        assertEquals(HttpStatus.ACCEPTED, request(c, "+628110000002", "6.6.6.2").getStatusCode());

        ResponseEntity<?> blocked = request(c, "+628110000003", "6.6.6.3");
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, blocked.getStatusCode());
        var problem = assertInstanceOf(org.springframework.http.ProblemDetail.class, blocked.getBody());
        assertEquals("OTP_GLOBAL_RATE_LIMITED", problem.getProperties().get("code"));
        assertEquals("900", blocked.getHeaders().getFirst("Retry-After"));
    }

    @Test
    void neverLogsPhoneOrCode() throws Exception {
        upstreamStatus = 500;
        AuthController c = controller();
        request(c, PHONE, "1.1.1.1");
        verify(c, PHONE, "654321", "1.1.1.1");
        for (int i = 0; i < 50 && logs.list.isEmpty(); i++) Thread.sleep(100);
        assertFalse(logs.list.isEmpty(), "the failed send should be logged");
        for (ILoggingEvent e : logs.list) {
            String line = e.getFormattedMessage();
            assertFalse(line.contains("8123456789") || line.contains("654321"), line);
        }
    }

    private static final class MovableClock extends Clock {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");

        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }
}
