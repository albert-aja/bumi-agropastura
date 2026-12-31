package com.bumi.agropastura.iot.ingest;

import com.bumi.agropastura.ops.RequestIdFilter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Caps POST /api/v1/ingest bodies at {@link #MAX_BYTES} (the route is reachable without a JWT).
 * A declared Content-Length over the cap is answered 413 here, without reading the body. A body without a
 * Content-Length (chunked) is wrapped in a counting stream that throws {@link BodyTooLargeException} once the cap is
 * passed; nothing reads it before device authentication (IngestAuthInterceptor), and IngestController maps the
 * exception to 413. Registered for the ingest path only (IngestWebConfig).
 */
public class IngestBodyLimitFilter extends OncePerRequestFilter {

    public static final long MAX_BYTES = 2_097_152;

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !"POST".equals(request.getMethod());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        if (req.getContentLengthLong() > MAX_BYTES) {
            res.setStatus(HttpStatus.PAYLOAD_TOO_LARGE.value());
            res.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
            res.getWriter().write("{\"type\":\"about:blank\",\"title\":\"Payload Too Large\",\"status\":413,"
                    + "\"detail\":\"request body exceeds " + MAX_BYTES + " bytes\"" + RequestIdFilter.jsonMember() + "}");
            return;
        }
        chain.doFilter(new LimitedRequest(req), res);
    }

    /** Thrown when an undeclared-length body passes the cap. An IOException so message converters propagate it. */
    public static class BodyTooLargeException extends IOException {
        public BodyTooLargeException() {
            super("request body exceeds " + MAX_BYTES + " bytes");
        }
    }

    private static final class LimitedRequest extends HttpServletRequestWrapper {
        private ServletInputStream stream;

        LimitedRequest(HttpServletRequest r) {
            super(r);
        }

        @Override
        public ServletInputStream getInputStream() throws IOException {
            if (stream == null) stream = new LimitedStream(super.getInputStream());
            return stream;
        }

        @Override
        public java.io.BufferedReader getReader() throws IOException {
            String enc = getCharacterEncoding() == null ? "UTF-8" : getCharacterEncoding();
            return new java.io.BufferedReader(new java.io.InputStreamReader(getInputStream(), enc));
        }
    }

    private static final class LimitedStream extends ServletInputStream {
        private final ServletInputStream in;
        private long count;

        LimitedStream(ServletInputStream in) {
            this.in = in;
        }

        private int counted(int n) throws BodyTooLargeException {
            if (n > 0) count += n;
            if (count > MAX_BYTES) throw new BodyTooLargeException();
            return n;
        }

        @Override public int read() throws IOException {
            int b = in.read();
            if (b >= 0) counted(1);
            return b;
        }
        @Override public int read(byte[] b, int off, int len) throws IOException { return counted(in.read(b, off, len)); }
        @Override public boolean isFinished() { return in.isFinished(); }
        @Override public boolean isReady() { return in.isReady(); }
        @Override public void setReadListener(ReadListener l) { in.setReadListener(l); }
    }
}
