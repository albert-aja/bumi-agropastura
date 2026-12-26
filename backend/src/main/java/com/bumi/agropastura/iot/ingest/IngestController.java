package com.bumi.agropastura.iot.ingest;

import com.bumi.agropastura.entity.Device;
import com.bumi.agropastura.iot.PaddockAlarmService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.*;

import java.time.Clock;
import java.util.List;

/**
 * The only non-farm-scoped route: devices authenticate with X-Device-Serial / X-Device-Key, never a user JWT.
 * Authentication happens in IngestAuthInterceptor, before the body is read; the body is capped by
 * IngestBodyLimitFilter. Ingest stores readings only; it never commands an actuator.
 */
@RestController
@RequiredArgsConstructor
@Slf4j
public class IngestController {

    public record IngestRequest(List<IngestReading> readings) {}

    public record PositionRequest(List<PositionFix> positions) {}

    private final IngestService ingest;
    private final PositionIngestService positions;
    private final Clock clock;
    private final PaddockAlarmService paddockAlarm;

    @PostMapping(IngestWebConfig.PATH)
    public IngestResult ingest(@RequestAttribute(IngestAuthInterceptor.DEVICE) Device device,
                               @RequestBody(required = false) IngestRequest body) {
        return ingest.ingest(device, body == null ? null : body.readings(), clock.instant());
    }

    @PostMapping(IngestWebConfig.POSITIONS_PATH)
    public IngestResult positions(@RequestAttribute(IngestAuthInterceptor.DEVICE) Device device,
                                  @RequestBody(required = false) PositionRequest body) {
        IngestResult result = positions.ingest(device, body == null ? null : body.positions(), clock.instant());
        if (result.accepted() > 0) {
            try {
                paddockAlarm.evaluate(device, clock.instant());   // after the fixes are committed
            } catch (RuntimeException e) {
                log.warn("paddock alarm failed for device {}", device.getSerial(), e);
            }
        }
        return result;
    }

    @ExceptionHandler(DeviceAuthException.class)
    ProblemDetail deviceAuth(DeviceAuthException e) {
        return ProblemDetail.forStatusAndDetail(e.status(), e.getMessage());
    }

    /** An undeclared-length body that passed the cap surfaces here, wrapped by the message converter. */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    ProblemDetail unreadable(HttpMessageNotReadableException e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof IngestBodyLimitFilter.BodyTooLargeException tooLarge) {
                return ProblemDetail.forStatusAndDetail(HttpStatus.PAYLOAD_TOO_LARGE, tooLarge.getMessage());
            }
        }
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "malformed request body");
    }
}
