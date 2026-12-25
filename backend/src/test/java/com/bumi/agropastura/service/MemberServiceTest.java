package com.bumi.agropastura.service;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.dao.PermissionDeniedDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;

class MemberServiceTest {

    /** The name is a convenience; bootstrap (sign-in on web and mobile) must survive a refused write. */
    @Test
    void remember_neverBreaksSignIn() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.update(anyString(), any(), any()))
                .thenThrow(new PermissionDeniedDataAccessException("denied", new RuntimeException()));
        Jwt jwt = Jwt.withTokenValue("t").header("alg", "none").subject(UUID.randomUUID().toString())
                .claim("email", "a@b.c").build();
        assertDoesNotThrow(() -> new MemberService(jdbc).remember(jwt));
    }
}
