package com.bumi.agropastura.ops;

import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class RequestIdFilterTest {

    private final RequestIdFilter filter = new RequestIdFilter();

    private record Seen(String inMdc, String header) {}

    private Seen send(String clientId) throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/v1/farms");
        if (clientId != null) req.addHeader("X-Request-Id", clientId);
        MockHttpServletResponse res = new MockHttpServletResponse();
        AtomicReference<String> inside = new AtomicReference<>();
        filter.doFilter(req, res, (rq, rs) -> inside.set(MDC.get("requestId")));
        return new Seen(inside.get(), res.getHeader("X-Request-Id"));
    }

    @Test
    void makesAnIdPutsItInMdcAndHeaderAndClearsMdc() throws Exception {
        Seen seen = send(null);
        assertDoesNotThrow(() -> UUID.fromString(seen.header()));
        assertEquals(seen.header(), seen.inMdc());
        assertNull(MDC.get("requestId"));
    }

    @Test
    void keepsAValidClientId() throws Exception {
        Seen seen = send("phone-1234abcd");
        assertEquals("phone-1234abcd", seen.header());
        assertEquals("phone-1234abcd", seen.inMdc());
    }

    @Test
    void replacesUnsafeClientIds() throws Exception {
        for (String bad : new String[]{"short", "a".repeat(65), "abc\ndef12345", "a".repeat(5000)}) {
            Seen seen = send(bad);
            assertNotEquals(bad, seen.header());
            assertDoesNotThrow(() -> UUID.fromString(seen.header()));
            assertEquals(seen.header(), seen.inMdc());
        }
    }

    @Test
    void clearsMdcWhenTheChainThrows() {
        assertThrows(IllegalStateException.class, () -> filter.doFilter(
                new MockHttpServletRequest("GET", "/x"), new MockHttpServletResponse(),
                (rq, rs) -> { throw new IllegalStateException("boom"); }));
        assertNull(MDC.get("requestId"));
    }
}
