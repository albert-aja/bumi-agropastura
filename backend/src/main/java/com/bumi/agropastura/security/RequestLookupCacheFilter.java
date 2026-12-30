package com.bumi.agropastura.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

/**
 * Opens a {@link RequestLookupCache} scope per HTTP request, clears it in finally,
 * and logs a single WARN line when an {@code /api/v1/**} request exceeds the configured latency threshold.
 */
@Component
public class RequestLookupCacheFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RequestLookupCacheFilter.class);
    private static final long DEFAULT_SLOW_REQUEST_MS = 1000L;

    private final long slowRequestMs;

    public RequestLookupCacheFilter() {
        this(DEFAULT_SLOW_REQUEST_MS);
    }

    @Autowired
    public RequestLookupCacheFilter(@Value("${bumi.perf.slow-request-ms:1000}") long slowRequestMs) {
        this.slowRequestMs = slowRequestMs;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long startNanos = System.nanoTime();
        RequestLookupCache.begin();
        try {
            chain.doFilter(request, response);
        } finally {
            RequestLookupCache.end();
            String uri = request.getRequestURI();
            if (uri != null && uri.startsWith("/api/v1/")) {
                long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
                if (elapsedMs >= slowRequestMs) {
                    log.warn("{} {} -> {} ({}ms)", request.getMethod(), uri, response.getStatus(), elapsedMs);
                }
            }
        }
    }
}
