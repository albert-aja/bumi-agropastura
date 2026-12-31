package com.bumi.agropastura.ops;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.boot.actuate.autoconfigure.observation.ObservationAutoConfiguration;
import org.springframework.boot.actuate.autoconfigure.scheduling.ScheduledTasksObservabilityAutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** The real Spring wiring: a scheduled run reaches the store under the same name the health list uses. */
class WorkerWiringTest {

    @Configuration
    @EnableScheduling
    static class Scheduling {
    }

    static class Ticker {
        @Scheduled(fixedDelayString = "PT1H")
        public void tick() {}
    }

    @Test
    void aScheduledRunIsRecordedUnderTheNameTheHealthListUses() {
        WorkerRunStore store = mock(WorkerRunStore.class);
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(
                        ObservationAutoConfiguration.class, ScheduledTasksObservabilityAutoConfiguration.class))
                .withUserConfiguration(Scheduling.class)
                .withBean(WorkerRunStore.class, () -> store)
                .withBean(SimpleMeterRegistry.class)
                .withBean(WorkerRunHandler.class)
                .withBean(WorkerHealth.class)
                .withBean(Ticker.class)
                .run(context -> {
                    verify(store, timeout(5000)).save(
                            eq("Ticker.tick"), any(), any(), eq(true), isNull(), startsWith("job-"), eq(0));
                    assertThat(context.getBean(WorkerHealth.class).statuses())
                            .extracting(WorkerHealth.WorkerStatus::worker).containsExactly("Ticker.tick");
                });
    }
}
