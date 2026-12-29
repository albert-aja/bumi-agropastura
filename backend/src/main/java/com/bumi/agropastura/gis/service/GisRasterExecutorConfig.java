package com.bumi.agropastura.gis.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.ThreadPoolExecutor;

/**
 * Dedicated bounded executor for heavy DEM terrain and Sentinel-2 raster jobs.
 * Keeps raster processing isolated from the core {@code @Scheduled} pool so slow jobs never stall
 * {@code JobWorker}, {@code OutboxDispatcher}, or {@code PaddockAlarmService}.
 */
@Configuration
public class GisRasterExecutorConfig {

    public static final String BEAN_NAME = "gisRasterExecutor";

    @Bean(name = BEAN_NAME)
    public ThreadPoolTaskExecutor gisRasterExecutor(
            @Value("${bumi.gis.raster-executor.core-pool-size:1}") int corePoolSize,
            @Value("${bumi.gis.raster-executor.max-pool-size:2}") int maxPoolSize,
            @Value("${bumi.gis.raster-executor.queue-capacity:16}") int queueCapacity) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(Math.max(1, corePoolSize));
        executor.setMaxPoolSize(Math.max(Math.max(1, corePoolSize), maxPoolSize));
        executor.setQueueCapacity(Math.max(1, queueCapacity));
        executor.setThreadNamePrefix("gis-raster-");
        // Never run heavy raster work on the caller's @Scheduled thread when saturated.
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        executor.setWaitForTasksToCompleteOnShutdown(false);
        executor.initialize();
        return executor;
    }
}

