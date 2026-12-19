package com.bumi.agropastura.iot.ingest;

import com.bumi.agropastura.entity.Device;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.*;

import java.time.Clock;
import java.util.List;

/**
 * The only non-farm-scoped route: devices authenticate with X-Device-Serial / X-Device-Key, never a user JWT.
 * Ingest stores readings only; it never commands an actuator.
 */
@RestController
@RequiredArgsConstructor
public class IngestController {

    public record IngestRequest(List<IngestReading> readings) {}

    private final DeviceAuthService auth;
    private final IngestService ingest;
    private final Clock clock;

    @PostMapping("/api/v1/ingest")
    public IngestResult ingest(@RequestHeader(value = "X-Device-Serial", required = false) String serial,
                               @RequestHeader(value = "X-Device-Key", required = false) String key,
                               @RequestBody(required = false) IngestRequest body) {
        Device d = auth.authenticate(serial, key);   // before looking at the body: unauthenticated callers learn nothing
        return ingest.ingest(d, body == null ? null : body.readings(), clock.instant());
    }

    @ExceptionHandler(DeviceAuthException.class)
    ProblemDetail deviceAuth(DeviceAuthException e) {
        return ProblemDetail.forStatusAndDetail(e.status(), e.getMessage());
    }
}
