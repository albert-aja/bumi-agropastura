package com.bumi.agropastura.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

class AuthControllerTest {

    private HttpServer server;

    @AfterEach
    void tearDown() {
        if (server != null) server.stop(0);
    }

    @Test
    void login_returns503_whenNotConfigured() {
        var props = new SecurityProperties(null, "secret", List.of(), null, "", "");
        var ctrl = new AuthController(props, new ObjectMapper());
        var res = ctrl.login(new AuthController.LoginRequest("a@b.com", "pw"), new MockHttpServletRequest());
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, res.getStatusCode());
    }

    @Test
    void login_and_refresh_proxyToSupabaseAuth() throws IOException {
        server = HttpServer.create(new InetSocketAddress(0), 0);
        server.createContext("/auth/v1/token", ex -> {
            String query = ex.getRequestURI().getQuery();
            String reqBody = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            byte[] out;
            int code;
            if (query != null && query.contains("grant_type=password") && reqBody.contains("bad")) {
                code = 400;
                out = "{\"error\":\"invalid_grant\"}".getBytes(StandardCharsets.UTF_8);
            } else {
                code = 200;
                out = """
                        {"access_token":"jwt-1","refresh_token":"ref-1","expires_in":3600,"user":{"id":"u-1"}}
                        """.getBytes(StandardCharsets.UTF_8);
            }
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(code, out.length);
            ex.getResponseBody().write(out);
            ex.close();
        });
        server.createContext("/auth/v1/logout", ex -> {
            ex.sendResponseHeaders(204, -1);
            ex.close();
        });
        server.start();

        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        var props = new SecurityProperties(null, "secret", List.of(), null, base, "anon-key");
        var ctrl = new AuthController(props, new ObjectMapper());

        ResponseEntity<?> ok = ctrl.login(new AuthController.LoginRequest("op@farm.id", "good"), new MockHttpServletRequest());
        assertEquals(HttpStatus.OK, ok.getStatusCode());
        var session = assertInstanceOf(AuthController.AuthSessionResponse.class, ok.getBody());
        assertEquals("jwt-1", session.accessToken());
        assertEquals("ref-1", session.refreshToken());
        assertEquals("u-1", session.userId());

        ResponseEntity<?> bad = ctrl.login(new AuthController.LoginRequest("op@farm.id", "bad"), new MockHttpServletRequest());
        assertEquals(HttpStatus.UNAUTHORIZED, bad.getStatusCode());

        ResponseEntity<?> ref = ctrl.refresh(new AuthController.RefreshRequest("ref-1"), new MockHttpServletRequest());
        assertEquals(HttpStatus.OK, ref.getStatusCode());

        ResponseEntity<Void> out = ctrl.logout("Bearer jwt-1");
        assertEquals(HttpStatus.NO_CONTENT, out.getStatusCode());
    }
}
