package com.bumi.agropastura.iot.ingest;

import org.junit.jupiter.api.Test;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mock.http.MockHttpInputMessage;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

/** The cap for bodies without a Content-Length (chunked), which MockMvc cannot send. */
class IngestBodyLimitFilterTest {

    /** A request that declares no Content-Length, like a chunked upload. */
    private static MockHttpServletRequest chunked(int bytes) {
        MockHttpServletRequest r = new MockHttpServletRequest("POST", "/api/v1/ingest") {
            @Override public int getContentLength() { return -1; }
            @Override public long getContentLengthLong() { return -1; }
        };
        r.setContent(new byte[bytes]);
        return r;
    }

    private static long drain(InputStream in) throws java.io.IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        in.transferTo(out);
        return out.size();
    }

    @Test
    void chunkedBodyOverCap_failsWhileReading() throws Exception {
        MockHttpServletResponse res = new MockHttpServletResponse();
        AtomicLong read = new AtomicLong(-1);
        assertThrows(IngestBodyLimitFilter.BodyTooLargeException.class, () ->
                new IngestBodyLimitFilter().doFilter(chunked((int) IngestBodyLimitFilter.MAX_BYTES + 1), res,
                        (rq, rs) -> read.set(drain(rq.getInputStream()))));
        assertEquals(-1, read.get());
    }

    @Test
    void chunkedBodyAtCap_passes() throws Exception {
        AtomicLong read = new AtomicLong(-1);
        new IngestBodyLimitFilter().doFilter(chunked((int) IngestBodyLimitFilter.MAX_BYTES), new MockHttpServletResponse(),
                (rq, rs) -> read.set(drain(rq.getInputStream())));
        assertEquals(IngestBodyLimitFilter.MAX_BYTES, read.get());
    }

    @Test
    void controllerMapsWrappedCapExceptionTo413_andOtherUnreadableTo400() {
        IngestController c = new IngestController(null, null, null, null);
        var tooLarge = new HttpMessageNotReadableException("I/O error",
                new IngestBodyLimitFilter.BodyTooLargeException(), new MockHttpInputMessage(new byte[0]));
        assertEquals(413, c.unreadable(tooLarge).getStatus());
        var bad = new HttpMessageNotReadableException("bad json", new MockHttpInputMessage(new byte[0]));
        assertEquals(400, c.unreadable(bad).getStatus());
    }
}
