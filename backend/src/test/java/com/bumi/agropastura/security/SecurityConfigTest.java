package com.bumi.agropastura.security;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;

import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The real JwtDecoder: what makes a request 401 before any farm check happens. */
class SecurityConfigTest {

    private static final String SECRET = "unit-test-secret-unit-test-secret-1234567890";
    private final JwtDecoder decoder = new SecurityConfig().jwtDecoder(new SecurityProperties("", SECRET, List.of()));

    private static String token(String secret, String aud, long expiresInMs) throws Exception {
        JWTClaimsSet c = new JWTClaimsSet.Builder().subject("11111111-1111-1111-1111-111111111111")
                .audience(aud).issueTime(new Date(System.currentTimeMillis() - 60_000))
                .expirationTime(new Date(System.currentTimeMillis() + expiresInMs)).build();
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), c);
        jwt.sign(new MACSigner(secret.getBytes(StandardCharsets.UTF_8)));
        return jwt.serialize();
    }

    @Test
    void validToken_isAccepted() throws Exception {
        Jwt jwt = decoder.decode(token(SECRET, "authenticated", 60_000));
        assertEquals("11111111-1111-1111-1111-111111111111", jwt.getSubject());
    }

    @Test
    void expiredToken_isRejected() throws Exception {
        assertThrows(JwtException.class, () -> decoder.decode(token(SECRET, "authenticated", -3_600_000)));
    }

    @Test
    void wrongAudience_isRejected() throws Exception {
        assertThrows(JwtException.class, () -> decoder.decode(token(SECRET, "anon", 60_000)));
    }

    @Test
    void wrongSignature_isRejected() throws Exception {
        assertThrows(JwtException.class,
                () -> decoder.decode(token("another-secret-another-secret-another-123456", "authenticated", 60_000)));
    }

    @Test
    void garbageToken_isRejected() {
        assertThrows(JwtException.class, () -> decoder.decode("not.a.jwt"));
    }

    @Test
    void startupFails_whenNoVerificationKeyIsConfigured() {
        assertThrows(IllegalStateException.class,
                () -> new SecurityConfig().jwtDecoder(new SecurityProperties("", "", List.of())));
        assertThrows(IllegalStateException.class,
                () -> new SecurityConfig().jwtDecoder(new SecurityProperties(null, null, List.of())));
    }
}
