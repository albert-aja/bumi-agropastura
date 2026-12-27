package com.bumi.agropastura.settings;

import com.bumi.agropastura.company.CompanyAnalyticsService;
import com.bumi.agropastura.entity.CalcConfigVersion;
import com.bumi.agropastura.fire.DryDayCounter;
import com.bumi.agropastura.forecast.ForecastService;
import com.bumi.agropastura.iot.SensorLimits;
import com.bumi.agropastura.livestock.LivestockMath;
import com.bumi.agropastura.mapper.CalcConfigVersionMapper;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.platform.ConfigResolver;
import com.bumi.agropastura.settings.RuntimeCalcConfig.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CalcConfigWiringTest {

    private static final UUID ORG = UUID.fromString("a0000000-0000-0000-0000-000000000001");
    private static final UUID FARM = UUID.fromString("c0000000-0000-0000-0000-000000000001");
    private static final LocalDate DAY = LocalDate.of(2026, 6, 15);

    @Test
    void configResolver_resolveOptional_returnsEmptyWhenUnseeded_andReturnsOrgOverride() {
        CalcConfigVersionMapper mapper = mock(CalcConfigVersionMapper.class);
        FarmMapper farms = mock(FarmMapper.class);
        ConfigResolver resolver = new ConfigResolver(mapper, farms);

        when(mapper.selectOne(any())).thenReturn(null);
        assertThat(resolver.resolveOptional("fire.dry_day", DAY, ORG)).isEmpty();

        CalcConfigVersion orgCfg = new CalcConfigVersion();
        orgCfg.setOrganizationId(ORG);
        orgCfg.setModule("fire.dry_day");
        orgCfg.setVersion(2);
        when(mapper.selectOne(any())).thenReturn(orgCfg);
        assertThat(resolver.resolveOptional("fire.dry_day", DAY, ORG))
                .isPresent()
                .get()
                .extracting(CalcConfigVersion::getOrganizationId)
                .isEqualTo(ORG);
    }

    @Test
    void runtimeCalcConfig_forFarm_fallsBackWhenUnseeded() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(contains("calc_config_versions"), eq(String.class), eq("fire.dry_day"), eq(DAY), eq(FARM)))
                .thenReturn(List.of());
        assertThat(RuntimeCalcConfig.forFarm(jdbc, "fire.dry_day", DAY, FARM)).isEmpty();
        assertThat(RuntimeCalcConfig.parseDryDay(null)).isEqualTo(DryDayConfig.DEFAULT);
        assertThat(RuntimeCalcConfig.parsePaddockAlarm(null)).isEqualTo(PaddockAlarmConfig.DEFAULT);
        assertThat(RuntimeCalcConfig.parseForecastRisk(null)).isEqualTo(ForecastRiskConfig.DEFAULT);
        assertThat(RuntimeCalcConfig.parseMachineRisk(null)).isEqualTo(MachineRiskConfig.DEFAULT);
        assertThat(RuntimeCalcConfig.parseLivestockCalendar(null)).isEqualTo(LivestockCalendarConfig.DEFAULT);
    }

    @Test
    void sensorLimits_respectsResolvedConfigOverride() {
        var custom = RuntimeCalcConfig.parseSensorLimits(
                Map.of("limits", Map.of("tank/level_pct", Map.of("low", true, "warning", 50, "critical", 25))),
                SensorLimits.defaultLimits());
        // 40% is OK under default (warn 30), WARNING under override (warn 50)
        assertThat(SensorLimits.level("tank", "level_pct", 40.0)).isEqualTo(SensorLimits.Level.OK);
        assertThat(SensorLimits.level("tank", "level_pct", 40.0, custom)).isEqualTo(SensorLimits.Level.WARNING);
        assertThat(SensorLimits.level("tank", "level_pct", 20.0, custom)).isEqualTo(SensorLimits.Level.CRITICAL);
    }

    @Test
    void dryDayCounter_respectsConfiguredWetDayThreshold() {
        Map<LocalDate, Double> rain = Map.of(
                DAY.minusDays(1), 1.5,
                DAY.minusDays(2), 0.2
        );
        // Under default wet_day_mm=1.0, yesterday is wet -> 0 dry days
        assertThat(DryDayCounter.count(DAY, rain, 7, 14, 1.0).days()).isEqualTo(0);
        // Under override wet_day_mm=2.0, both days are dry -> 2 dry days
        assertThat(DryDayCounter.count(DAY, rain, 7, 14, 2.0).days()).isEqualTo(2);
    }

    @Test
    void forecastRisk_respectsConfiguredRejectPct() {
        ForecastRiskConfig strict = new ForecastRiskConfig(5.0, 10.0, 2.5, 3.5, 3, 5, 4.5, 8.5, 4.0);
        // 10% reject (10 / 100) is clean under default (15%), WARNING under strict (5%)
        assertThat(ForecastService.rejectRateFlag(UUID.randomUUID(), "LOT-1", DAY,
                new BigDecimal("90"), new BigDecimal("10"))).isNull();
        var flag = ForecastService.rejectRateFlag(UUID.randomUUID(), "LOT-1", DAY,
                new BigDecimal("90"), new BigDecimal("10"), strict);
        assertThat(flag).isNotNull();
        assertThat(flag.severity()).isEqualTo("WARNING");
    }

    @Test
    void machineRisk_respectsConfiguredScoreCutoffs() {
        MachineRiskConfig strict = new MachineRiskConfig(
                2, 10, 50,
                2, 30, 1, 15,
                20.0, 25, 10.0, 12,
                60, 20, 30, 10,
                300.0, 15, 50, 25);
        // With 2 logs / 15 days and 1 breakdown: insufficient under default, medium/high under strict
        var def = CompanyAnalyticsService.scoreMachineRisk(2, 15, new BigDecimal("350"), 1, BigDecimal.ZERO, 40, false);
        var ovr = CompanyAnalyticsService.scoreMachineRisk(2, 15, new BigDecimal("350"), 1, BigDecimal.ZERO, 40, false, strict);
        assertThat(def.sufficientHistory()).isFalse();
        assertThat(ovr.sufficientHistory()).isTrue();
        assertThat(ovr.riskLevel()).isEqualTo("medium");
    }

    @Test
    void livestockCalendar_respectsConfiguredGraceDays() {
        UUID dam = UUID.randomUUID();
        var fact = new LivestockMath.MatingFact(
                UUID.randomUUID(), dam, "C-1", "cattle", DAY.minusDays(31), DAY.plusDays(252), false, 21);
        // Heat check was 10 days ago: dropped under default grace=7, kept under override grace=14
        assertThat(LivestockMath.breedingCalendar(List.of(fact), DAY, 7, 60))
                .extracting(e -> e.kind()).containsExactly("due");
        assertThat(LivestockMath.breedingCalendar(List.of(fact), DAY, 14, 60))
                .extracting(e -> e.kind()).containsExactly("heat_check", "due");
    }

    @Test
    void vaccineDrafts_parsesConfigOverrideOrFallsBack() {
        var fallback = List.of(new VaccineDraftConfig("PMK", 90, 90, 28, 180, null));
        assertThat(RuntimeCalcConfig.parseVaccineDrafts(null, fallback)).isEqualTo(fallback);
        var parsed = RuntimeCalcConfig.parseVaccineDrafts(
                Map.of("drafts", List.of(Map.of(
                        "disease", "PMK",
                        "first_age_days", 120,
                        "first_age_dam_days", 120,
                        "dose2_gap_days", 30,
                        "repeat_days", 180))),
                fallback);
        assertThat(parsed).hasSize(1);
        assertThat(parsed.get(0).firstAgeDays()).isEqualTo(120);
        assertThat(parsed.get(0).dose2GapDays()).isEqualTo(30);
    }

    @Test
    void vaccineRules_effectiveSoonDays_usesConfigOrFallsBackTo14() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(contains("calc_config_versions"), eq(String.class), eq("livestock.calendar"), eq(DAY), eq(FARM)))
                .thenReturn(List.of("{\"heat_grace_days\":7,\"due_overdue_grace_days\":60,\"vaccine_due_soon_days\":21}"))
                .thenReturn(List.of());

        assertThat(com.bumi.agropastura.livestock.vaccine.VaccineRules.effectiveSoonDays(jdbc, FARM, DAY)).isEqualTo(21);
        assertThat(com.bumi.agropastura.livestock.vaccine.VaccineRules.effectiveSoonDays(jdbc, FARM, DAY)).isEqualTo(14);
    }
}
