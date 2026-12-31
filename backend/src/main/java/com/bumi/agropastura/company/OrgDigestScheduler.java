package com.bumi.agropastura.company;

import com.bumi.agropastura.ops.WorkerRun;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Hourly check for due advisory CSV/PDF email digest schedules. */
@Slf4j
@Component
@RequiredArgsConstructor
public class OrgDigestScheduler {

    private final OrgDigestService service;

    @Scheduled(cron = "0 5 * * * *")
    public void checkDueDigests() {
        try {
            int count = service.runDueSchedules();
            if (count > 0) {
                log.info("Executed {} due org digest schedule(s)", count);
            }
        } catch (Exception ex) {
            WorkerRun.failed(ex);
            log.warn("Org digest scheduler run failed", ex);
        }
    }
}
