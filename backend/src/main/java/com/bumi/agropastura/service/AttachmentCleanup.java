package com.bumi.agropastura.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Removes abandoned pending photo uploads older than the configured retention period. */
@Slf4j
@Component
public class AttachmentCleanup {

    private final AttachmentService attachments;
    private final boolean enabled;
    private final int maxAgeDays;

    public AttachmentCleanup(AttachmentService attachments,
                             @Value("${bumi.jobs.enabled:true}") boolean enabled,
                             @Value("${bumi.attachments.pending-max-age-days:7}") int maxAgeDays) {
        this.attachments = attachments;
        this.enabled = enabled;
        this.maxAgeDays = maxAgeDays;
    }

    @Scheduled(cron = "0 30 3 * * *")
    public void scheduled() {
        if (!enabled) return;
        int removed = run();
        if (removed > 0) {
            log.info("removed {} stale pending attachment(s)", removed);
        }
    }

    public int run() {
        return attachments.cleanupPending(maxAgeDays);
    }
}
