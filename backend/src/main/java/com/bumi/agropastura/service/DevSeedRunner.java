package com.bumi.agropastura.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.entity.FieldReading;
import com.bumi.agropastura.entity.Zone;
import com.bumi.agropastura.mapper.FieldReadingMapper;
import com.bumi.agropastura.mapper.ZoneMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Local dev only (run with --spring.profiles.active=dev-seed after supabase/seed/001_v1_dev_seed.sql).
 * Calculates the seeded days in order. Idempotency keys make it safe to restart.
 */
@Component
@Profile("dev-seed")
@RequiredArgsConstructor
public class DevSeedRunner implements CommandLineRunner {

    private final ZoneMapper zones;
    private final FieldReadingMapper readings;
    private final RunService runs;

    @Override
    public void run(String... args) {
        for (Zone z : zones.selectList(new LambdaQueryWrapper<Zone>().orderByAsc(Zone::getCode))) {
            // one run per seeded reading day, oldest first (each day's opening comes from the previous accepted one)
            for (FieldReading rd : readings.selectList(new LambdaQueryWrapper<FieldReading>()
                    .eq(FieldReading::getZoneId, z.getId()).eq(FieldReading::getIsCurrent, true)
                    .orderByAsc(FieldReading::getReadingDate))) {
                LocalDate date = rd.getReadingDate();
                var res = runs.run(z, date, "dev-seed-" + z.getCode() + "-" + date, (UUID) null);
                System.out.printf("seed run %s %s -> %s%s%n", z.getCode(), date, res.status(), res.replayed() ? " (replayed)" : "");
            }
        }
    }
}
