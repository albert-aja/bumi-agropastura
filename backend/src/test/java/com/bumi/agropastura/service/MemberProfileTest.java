package com.bumi.agropastura.service;

import com.bumi.agropastura.controller.ApiController;
import com.bumi.agropastura.dto.ApiDtos.ProfileDto;
import com.bumi.agropastura.dto.ApiDtos.UpdateProfileRequest;
import com.bumi.agropastura.setup.SetupException;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class MemberProfileTest {

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final MemberService members = new MemberService(jdbc);
    private final UUID me = UUID.randomUUID();

    @Test
    void renameStoresTheTrimmedNameOnTheCallersRow() {
        assertEquals("Budi Santoso", members.rename(me, "  Budi Santoso  ", "Budi@Farm.id"));
        verify(jdbc).update(anyString(), eq(me), eq("Budi Santoso"), eq("budi@farm.id"));
    }

    @Test
    void renameAcceptsEightyCharactersAndRefusesTheRest() {
        assertEquals(80, members.rename(me, "a".repeat(80), null).length());
        JdbcTemplate untouched = mock(JdbcTemplate.class);
        for (String bad : new String[]{null, "", "   ", "a".repeat(81), "Bu\ndi", "Bu\u0000di", "Bu\u2028di"}) {
            SetupException e = assertThrows(SetupException.class,
                    () -> new MemberService(untouched).rename(me, bad, null));
            assertEquals("VALIDATION_ERROR", e.code());
        }
        verifyNoInteractions(untouched);
    }

    /** The request body has no user id, so nobody can rename anyone else. */
    @Test
    void endpointUsesTheTokensUserId() {
        ApiController api = new ApiController(null, null, null, null, null, null, null, null, null, null, null,
                members, null, null, null);
        Jwt jwt = Jwt.withTokenValue("t").header("alg", "none").subject(me.toString()).build();
        ProfileDto res = api.updateProfile(new UpdateProfileRequest("Sari"), new JwtAuthenticationToken(jwt));
        assertEquals(new ProfileDto(me, "Sari"), res);
        ArgumentCaptor<Object> userId = ArgumentCaptor.forClass(Object.class);
        verify(jdbc).update(anyString(), userId.capture(), eq("Sari"), eq(null));
        assertEquals(me, userId.getValue());
        assertEquals(1, UpdateProfileRequest.class.getRecordComponents().length);
    }

    /** A second sign-in must not put the token's name back over the one the person typed. */
    @Test
    void signInNeverOverwritesAStoredName() {
        Jwt jwt = Jwt.withTokenValue("t").header("alg", "none").subject(me.toString())
                .claim("email", "a@b.c").build();
        members.remember(jwt);
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).update(sql.capture(), eq(me), eq("a"), eq("a@b.c"));
        String onConflict = sql.getValue().substring(sql.getValue().indexOf("do update"));
        org.junit.jupiter.api.Assertions.assertFalse(onConflict.contains("display_name"));
    }
}
