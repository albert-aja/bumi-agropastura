package com.bumi.agropastura.security;

import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.entity.FarmMembership;
import com.bumi.agropastura.entity.OrganizationMembership;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.mapper.FarmMembershipMapper;
import com.bumi.agropastura.mapper.OrganizationMembershipMapper;
import com.bumi.agropastura.mapper.ZoneMapper;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.IOException;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Lookups are memoized inside one request only; nothing leaks into the next one. */
class RequestLookupCacheTest {

    private final FarmMapper farms = mock(FarmMapper.class);
    private final OrganizationMembershipMapper orgs = mock(OrganizationMembershipMapper.class);
    private final FarmMembershipMapper farmMs = mock(FarmMembershipMapper.class);
    private final FarmAccessGuard guard = new FarmAccessGuard(farms, orgs, farmMs, mock(ZoneMapper.class));
    private final RequestLookupCacheFilter filter = new RequestLookupCacheFilter();

    private final UUID user = UUID.randomUUID();
    private final UUID org = UUID.randomUUID();
    private final UUID farmId = UUID.randomUUID();

    @BeforeEach
    void stubs() {
        Farm f = new Farm();
        f.setId(farmId);
        f.setOrganizationId(org);
        when(farms.selectById(farmId)).thenReturn(f);
        OrganizationMembership o = new OrganizationMembership();
        o.setRole("supervisor");
        when(orgs.selectOne(any())).thenReturn(o);
        FarmMembership m = new FarmMembership();
        m.setRole("supervisor");
        when(farmMs.selectOne(any())).thenReturn(m);
    }

    @AfterEach
    void closeScope() {
        RequestLookupCache.end();
    }

    private void request(Runnable body) throws ServletException, IOException {
        filter.doFilter(new MockHttpServletRequest(), new MockHttpServletResponse(),
                new MockFilterChain(new jakarta.servlet.http.HttpServlet() {
                    @Override
                    protected void service(jakarta.servlet.http.HttpServletRequest req,
                                           jakarta.servlet.http.HttpServletResponse res) {
                        body.run();
                    }
                }));
    }

    @Test
    void repeatedGuardCallsInOneRequestHitEachTableOnce() throws Exception {
        request(() -> {
            guard.require(user, farmId, Role.SUPERVISOR);
            guard.requireScope(user, farmId, Role.SUPERVISOR, "all");
            guard.effectiveScopes(user, farmId);
            guard.isOrganizationManager(user, farmId);
            guard.isOrganizationOwner(user, farmId);
        });
        verify(farms, times(1)).selectById(farmId);
        verify(orgs, times(1)).selectOne(any());
        verify(farmMs, times(1)).selectOne(any());
    }

    @Test
    void nothingIsCachedAcrossRequests() throws Exception {
        request(() -> guard.require(user, farmId, Role.SUPERVISOR));
        assertFalse(RequestLookupCache.active());
        request(() -> guard.require(user, farmId, Role.SUPERVISOR));
        verify(farms, times(2)).selectById(farmId);
        verify(orgs, times(2)).selectOne(any());
        verify(farmMs, times(2)).selectOne(any());
    }

    @Test
    void revokedMembershipIsSeenByTheNextRequest() throws Exception {
        request(() -> assertTrue(guard.effectiveRole(user, farmId).isPresent()));
        when(orgs.selectOne(any())).thenReturn(null);
        request(() -> assertTrue(guard.effectiveRole(user, farmId).isEmpty()));
    }

    @Test
    void scopeIsClearedEvenWhenTheRequestFails() {
        assertThrows(IllegalStateException.class, () -> request(() -> {
            guard.require(user, farmId, Role.SUPERVISOR);
            throw new IllegalStateException("boom");
        }));
        assertFalse(RequestLookupCache.active());
    }

    @Test
    void outsideARequestEveryCallGoesToTheDatabase() {
        guard.require(user, farmId, Role.SUPERVISOR);
        guard.require(user, farmId, Role.SUPERVISOR);
        verify(farms, times(2)).selectById(farmId);
    }

    @Test
    void absentRowsAreNotCached() {
        RequestLookupCache.begin();
        int[] calls = {0};
        assertNull(RequestLookupCache.<String>get("k", () -> { calls[0]++; return null; }));
        assertEquals("v", RequestLookupCache.get("k", () -> { calls[0]++; return "v"; }));
        assertEquals("v", RequestLookupCache.get("k", () -> { calls[0]++; return "x"; }));
        assertEquals(2, calls[0]);
    }
}
