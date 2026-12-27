package com.bumi.agropastura.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.OptionalInt;
import java.util.UUID;

/**
 * Applies per-user request limits to authenticated routes and per-(device serial, remote IP) limits
 * to ingest endpoints so a stranger spoofing a known serial cannot block the real device.
 */
public class RateLimitFilter extends OncePerRequestFilter {

    private final RateLimiter userLimiter;
    private final RateLimiter deviceLimiter;

    public RateLimitFilter(RateLimiter userLimiter, RateLimiter deviceLimiter) {
        this.userLimiter = userLimiter;
        this.deviceLimiter = deviceLimiter;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String path = request.getRequestURI();
        if ("/actuator/health".equals(path)) {
            filterChain.doFilter(request, response);
            return;
        }

        OptionalInt wait = OptionalInt.empty();
        if (isIngest(path)) {
            String serial = request.getHeader("X-Device-Serial");
            String remote = request.getRemoteAddr();
            String key = "dev:" + (serial == null || serial.isBlank() ? "unknown" : serial.trim())
                    + "@" + (remote == null ? "unknown" : remote);
            wait = deviceLimiter.tryTake(key);
        } else {
            UUID userId = TenantContext.currentUserId();
            if (userId != null) {
                wait = userLimiter.tryTake("usr:" + userId);
            }
        }

        if (wait.isPresent()) {
            int retryAfter = wait.getAsInt();
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            response.setHeader("Retry-After", Integer.toString(retryAfter));
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.getWriter().write(
                    "{\"status\":429,\"title\":\"Too Many Requests\",\"code\":\"TOO_MANY_REQUESTS\","
                            + "\"detail\":\"Rate limit exceeded; retry after " + retryAfter + "s\"}");
            return;
        }
        filterChain.doFilter(request, response);
    }

    private static boolean isIngest(String path) {
        return "/api/v1/ingest".equals(path) || "/api/v1/ingest/positions".equals(path);
    }
}
