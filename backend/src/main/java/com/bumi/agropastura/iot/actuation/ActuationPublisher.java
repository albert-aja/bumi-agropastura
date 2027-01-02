package com.bumi.agropastura.iot.actuation;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Outbound publisher boundary for opt-in actuation commands.
 * Kept strictly separate from MqttBridge (which remains telemetry/position-only).
 * Default implementation logs safely without sending any live hardware traffic.
 */
public interface ActuationPublisher {
    String mode();
    boolean publish(UUID farmId, UUID commandId, UUID targetDeviceId, String actionType, Integer maxRuntimeSec);

    @Slf4j
    @Component
    class NoOpActuationPublisher implements ActuationPublisher {
        @Override
        public String mode() {
            return "dry_run_log";
        }

        @Override
        public boolean publish(UUID farmId, UUID commandId, UUID targetDeviceId, String actionType, Integer maxRuntimeSec) {
            log.info("actuation dry_run_log farm={} command={} device={} action={} maxRuntimeSec={}",
                    farmId, commandId, targetDeviceId, actionType, maxRuntimeSec);
            return true;
        }
    }
}
