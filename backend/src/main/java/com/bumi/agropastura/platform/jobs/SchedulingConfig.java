package com.bumi.agropastura.platform.jobs;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Scheduling exists only when bumi.jobs.enabled=true; with it off, @Scheduled methods are never invoked. */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "bumi.jobs.enabled", havingValue = "true")
public class SchedulingConfig {}
