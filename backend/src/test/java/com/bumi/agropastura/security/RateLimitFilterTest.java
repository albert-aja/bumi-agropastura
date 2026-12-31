package com.bumi.agropastura.security;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class RateLimitFilterTest {

    private final Clock fixed = Clock.fixed(Instant.parse("2026-12-28T00:00:00Z"), ZoneOffset.UTC);

    @AfterEach
    void cleanup() {
        TenantContext.clear();
        MDC.clear();
    }

    @Test
    void overLimitReturns429WithRetryAfterAndCode() throws Exception {
        RateLimitFilter filter = new RateLimitFilter(new RateLimiter(1, fixed), new RateLimiter(1, fixed));
        TenantContext.setUserId(UUID.fromString("00000000-0000-0000-0000-000000000001"));

        MockHttpServletResponse res1 = new MockHttpServletResponse();
        filter.doFilter(new MockHttpServletRequest("GET", "/api/v1/farms"), res1, new MockFilterChain());
        assertEquals(200, res1.getStatus());

        MockHttpServletResponse res2 = new MockHttpServletResponse();
        filter.doFilter(new MockHttpServletRequest("GET", "/api/v1/farms"), res2, new MockFilterChain());
        assertEquals(429, res2.getStatus());
        assertNotNull(res2.getHeader("Retry-After"));
        assertTrue(res2.getContentAsString().contains("TOO_MANY_REQUESTS"));

        // Different user is not affected.
        TenantContext.setUserId(UUID.fromString("00000000-0000-0000-0000-000000000002"));
        MockHttpServletResponse res3 = new MockHttpServletResponse();
        filter.doFilter(new MockHttpServletRequest("GET", "/api/v1/farms"), res3, new MockFilterChain());
        assertEquals(200, res3.getStatus());
    }

    @Test
    void refusalBodyCarriesTheRequestId() throws Exception {
        RateLimitFilter filter = new RateLimitFilter(new RateLimiter(1, fixed), new RateLimiter(1, fixed));
        TenantContext.setUserId(UUID.fromString("00000000-0000-0000-0000-000000000003"));
        MDC.put("requestId", "req-12345678");
        filter.doFilter(new MockHttpServletRequest("GET", "/api/v1/farms"), new MockHttpServletResponse(), new MockFilterChain());
        MockHttpServletResponse refused = new MockHttpServletResponse();
        filter.doFilter(new MockHttpServletRequest("GET", "/api/v1/farms"), refused, new MockFilterChain());
        assertEquals(429, refused.getStatus());
        assertTrue(refused.getContentAsString().contains("\"requestId\":\"req-12345678\""));
    }

    @Test
    void ingestLimitsBySerialAndRemoteAddressSeparately() throws Exception {
        RateLimitFilter filter = new RateLimitFilter(new RateLimiter(1, fixed), new RateLimiter(1, fixed));

        MockHttpServletRequest stranger = new MockHttpServletRequest("POST", "/api/v1/ingest");
        stranger.addHeader("X-Device-Serial", "DEV-01");
        stranger.setRemoteAddr("10.0.0.99");
        MockHttpServletResponse s1 = new MockHttpServletResponse();
        filter.doFilter(stranger, s1, new MockFilterChain());
        assertEquals(200, s1.getStatus());

        MockHttpServletResponse s2 = new MockHttpServletResponse();
        filter.doFilter(stranger, s2, new MockFilterChain());
        assertEquals(429, s2.getStatus());

        // Real device with same serial from different IP still passes.
        MockHttpServletRequest real = new MockHttpServletRequest("POST", "/api/v1/ingest");
        real.addHeader("X-Device-Serial", "DEV-01");
        real.setRemoteAddr("192.168.1.10");
        MockHttpServletResponse r1 = new MockHttpServletResponse();
        filter.doFilter(real, r1, new MockFilterChain());
        assertEquals(200, r1.getStatus());
    }

    @Test
    void actuatorHealthIsNeverLimited() throws Exception {
        RateLimitFilter filter = new RateLimitFilter(new RateLimiter(1, fixed), new RateLimiter(1, fixed));
        TenantContext.setUserId(UUID.fromString("00000000-0000-0000-0000-000000000001"));
        for (int i = 0; i < 5; i++) {
            MockHttpServletResponse res = new MockHttpServletResponse();
            filter.doFilter(new MockHttpServletRequest("GET", "/actuator/health"), res, new MockFilterChain());
            assertEquals(200, res.getStatus());
        }
    }
}
