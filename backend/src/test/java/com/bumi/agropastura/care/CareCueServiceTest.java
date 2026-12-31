package com.bumi.agropastura.care;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CareCueServiceTest {

    private static final Instant NOW = Instant.parse("2027-01-01T00:00:00Z");

    private final CueContext ctx = new CueContext(UUID.randomUUID(), ZoneId.of("Asia/Jayapura"), NOW,
            CareCueConfig.from(Map.of("horizon_days", 14)));

    private static CueRule rule(String module, String scope, Function<CueContext, List<CareCueDto>> body) {
        return new CueRule() {
            @Override public String module() { return module; }
            @Override public String scope() { return scope; }
            @Override public List<CareCueDto> cues(CueContext c) { return body.apply(c); }
        };
    }

    private static CareCueDto cue(String code, Instant from, Instant until) {
        return CareCueDto.of(code, "herd", new UUID(0, 1), "H1",
                OffsetDateTime.parse(from.toString()), OffsetDateTime.parse(until.toString()), Map.of(), false);
    }

    private static CareCueDto current(String code) {
        return cue(code, NOW.minusSeconds(3600), NOW.plusSeconds(3600));
    }

    private static List<String> codes(List<CareCueDto> cues) {
        return cues.stream().map(CareCueDto::code).toList();
    }

    private static CareCueService service(CueRule... rules) {
        return new CareCueService(List.of(rules), null, null, null, null, null);
    }

    @Test
    void cuesOutsideHorizon_areDropped() {
        Instant horizon = NOW.plusSeconds(14 * 86400L);
        CareCueService service = service(rule("livestock", "livestock", c -> List.of(
                cue("ended", NOW.minusSeconds(7200), NOW),
                cue("running", NOW.minusSeconds(3600), NOW.plusSeconds(1)),
                cue("soon", horizon.minusSeconds(1), horizon.plusSeconds(60)),
                cue("later", horizon, horizon.plusSeconds(60)))));

        assertEquals(List.of("running", "soon"), codes(service.collect(ctx, Set.of("all"), m -> true)));
    }

    @Test
    void ruleOfDisabledModule_isNotCalled() {
        CareCueService service = service(
                rule("aquaculture", "aquaculture", c -> { throw new AssertionError("called"); }),
                rule("livestock", "livestock", c -> List.of(current("kept"))));

        assertEquals(List.of("kept"),
                codes(service.collect(ctx, Set.of("all"), "livestock"::equals)));
    }

    @Test
    void ruleOutsideCallerScope_isNotCalled() {
        CareCueService service = service(
                rule("livestock", "livestock", c -> { throw new AssertionError("called"); }),
                rule("crop_plantation", "crop", c -> List.of(current("kept"))));

        assertEquals(List.of("kept"), codes(service.collect(ctx, Set.of("crop"), m -> true)));
    }

    @Test
    void oneFailingRule_doesNotHideTheOthers() {
        Logger logger = (Logger) LoggerFactory.getLogger(CareCueService.class);
        ListAppender<ILoggingEvent> log = new ListAppender<>();
        log.start();
        logger.addAppender(log);
        try {
            CareCueService service = service(
                    rule("livestock", "livestock", c -> { throw new IllegalStateException("boom"); }),
                    rule("livestock", "livestock", c -> List.of(current("kept"))));

            assertEquals(List.of("kept"), codes(service.collect(ctx, Set.of("all"), m -> true)));
            assertTrue(log.list.stream().anyMatch(e -> e.getThrowableProxy() != null
                    && "boom".equals(e.getThrowableProxy().getMessage())));
        } finally {
            logger.detachAppender(log);
        }
    }

    @Test
    void failingRule_isReportedByItsFamily() {
        CueRule spray = new CueRule() {
            @Override public String module() { return "crop_plantation"; }
            @Override public String scope() { return "crop"; }
            @Override public String family() { return "spray"; }
            @Override public List<CareCueDto> cues(CueContext c) { throw new IllegalStateException("boom"); }
        };
        CareCueService service = service(spray, rule("livestock", "livestock", c -> List.of(current("kept"))));
        Set<String> failed = new TreeSet<>();

        assertEquals(List.of("kept"), codes(service.collect(ctx, Set.of("all"), m -> true, failed)));
        assertEquals(Set.of("spray"), failed);
    }

    @Test
    void dayWindow_startsAtFarmMidnight() {
        OffsetDateTime from = ctx.dayStart(LocalDate.of(2027, 1, 10));

        assertEquals(OffsetDateTime.parse("2027-01-09T15:00:00Z"), from);
        CareCueDto cue = CareCueDto.of("x", "herd", new UUID(0, 1), "H1", from, from.plusDays(1), Map.of(), true);
        assertEquals("x:00000000-0000-0000-0000-000000000001:2027-01-09T15:00Z", cue.id());
    }

    @Test
    void config_missingKeysAreNull() {
        CareCueConfig empty = CareCueConfig.from(Map.of());

        assertNull(empty.horizonDays());
        assertNull(empty.recentSprayHours());
        assertNull(empty.fastingDaysBefore("livestock"));
        assertNull(empty.gradingEveryDays("CATFISH"));
        assertNull(empty.harvestTargetHours("fish"));
        assertNull(empty.flock("ANY").broodingUntilDay());
        assertTrue(empty.placeholder());
    }

    @Test
    void config_readsNestedKeys() {
        CareCueConfig config = CareCueConfig.from(Map.of(
                "recent_spray_hours", 24,
                "fasting_days_before", Map.of("livestock", 1),
                "flock", Map.of("BROILER", Map.of("grower_from_day", 15))));

        assertEquals(24, config.recentSprayHours());
        assertEquals(1, config.fastingDaysBefore("livestock"));
        assertEquals(15, config.flock("BROILER").growerFromDay());
        assertNull(config.flock("BROILER").lateGrowthFromDay());
    }
}
