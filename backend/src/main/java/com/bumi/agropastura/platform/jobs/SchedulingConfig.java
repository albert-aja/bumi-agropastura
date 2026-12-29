package com.bumi.agropastura.platform.jobs;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Scheduling exists only when bumi.jobs.enabled=true and bumi.workers.enabled is not false (missing counts as true);
 * with either off, @Scheduled methods are never invoked.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = {"bumi.jobs.enabled", "bumi.workers.enabled"}, havingValue = "true", matchIfMissing = true)
public class SchedulingConfig {}
