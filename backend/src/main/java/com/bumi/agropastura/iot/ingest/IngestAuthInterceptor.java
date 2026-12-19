package com.bumi.agropastura.iot.ingest;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Authenticates the device from X-Device-Serial / X-Device-Key before Spring resolves handler arguments, so the
 * request body is never read (or parsed) for unauthenticated callers. Failures throw DeviceAuthException, which
 * IngestController turns into the 401/403 ProblemDetail. The device is passed on as request attribute {@link #DEVICE}.
 */
@Component
@RequiredArgsConstructor
public class IngestAuthInterceptor implements HandlerInterceptor {

    public static final String DEVICE = "com.bumi.agropastura.iot.ingest.device";

    private final DeviceAuthService auth;

    @Override
    public boolean preHandle(HttpServletRequest req, HttpServletResponse res, Object handler) {
        if (!"POST".equals(req.getMethod())) return true;
        req.setAttribute(DEVICE, auth.authenticate(req.getHeader("X-Device-Serial"), req.getHeader("X-Device-Key")));
        return true;
    }
}
