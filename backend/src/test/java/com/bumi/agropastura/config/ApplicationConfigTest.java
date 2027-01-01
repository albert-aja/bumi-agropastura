package com.bumi.agropastura.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.io.ClassPathResource;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.util.ClassUtils;

import java.util.Arrays;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** application.yml settings that keep the scheduled jobs independent (no DB needed). */
class ApplicationConfigTest {

    @Test
    void schedulerHasAThreadPerScheduledJob_andAggregationHasATimeBudget() {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new ClassPathResource("application.yml"));
        Properties p = yaml.getObject();
        assertEquals(String.valueOf(scheduledMethods()), p.getProperty("spring.task.scheduling.pool.size"));
        assertEquals("PT60S", p.getProperty("bumi.aggregation.time-budget"));
        assertEquals("${BUMI_SERVER_SHUTDOWN:graceful}", p.getProperty("server.shutdown"));
        assertEquals("${BUMI_SHUTDOWN_TIMEOUT:30s}", p.getProperty("spring.lifecycle.timeout-per-shutdown-phase"));
        assertEquals("${BUMI_SCHEDULER_AWAIT_TERMINATION:true}",
                p.getProperty("spring.task.scheduling.shutdown.await-termination"));
        assertEquals("${BUMI_SCHEDULER_AWAIT_PERIOD:30s}",
                p.getProperty("spring.task.scheduling.shutdown.await-termination-period"));
    }

    private static long scheduledMethods() {
        var scan = new ClassPathScanningCandidateComponentProvider(true);
        return scan.findCandidateComponents("com.bumi.agropastura").stream()
                .map(d -> ClassUtils.resolveClassName(d.getBeanClassName(), null))
                .flatMap(c -> Arrays.stream(c.getDeclaredMethods()))
                .filter(m -> m.isAnnotationPresent(Scheduled.class))
                .count();
    }
}
