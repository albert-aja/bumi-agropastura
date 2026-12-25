package com.bumi.agropastura.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.ClassPathResource;

import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** application.yml settings that keep the scheduled jobs independent (no DB needed). */
class ApplicationConfigTest {

    @Test
    void schedulerHasAThreadPerScheduledJob_andAggregationHasATimeBudget() {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new ClassPathResource("application.yml"));
        Properties p = yaml.getObject();
        assertEquals("14", p.getProperty("spring.task.scheduling.pool.size"));
        assertEquals("PT60S", p.getProperty("bumi.aggregation.time-budget"));
    }
}
