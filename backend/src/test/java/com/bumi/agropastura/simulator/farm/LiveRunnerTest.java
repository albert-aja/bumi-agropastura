package com.bumi.agropastura.simulator.farm;

import com.bumi.agropastura.simulator.*;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.time.*;
import java.util.*;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.*;

class LiveRunnerTest {
    static final ZoneId ZONE = ZoneId.of("Asia/Jakarta");
    static final Instant NOW = Instant.parse("2026-12-24T03:00:30Z");
    static final DeviceType TYPE = new DeviceType("T", 60, Map.of("v", new DeviceType.Channel("u", 0, 100, Map.of())));

    static final class FakeClock extends Clock {
        Instant now = NOW;
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId z) { return this; }
        @Override public Instant instant() { return now; }
    }

    static final class Sink implements IngestSink {
        final List<String> keys = new ArrayList<>();
        final List<SimReading> got = new ArrayList<>();
        final FakeClock clock;
        Predicate<String> fail = serial -> false;
        int status;
        int maxBatch;

        Sink(FakeClock clock) { this.clock = clock; }

        @Override public IngestResultDto send(String serial, String key, List<SimReading> batch) {
            if (fail.test(serial)) throw new IngestException(status, "no");
            maxBatch = Math.max(maxBatch, batch.size());
            for (SimReading r : batch) {
                assertFalse(r.ts().isAfter(clock.now), "future " + r);
                keys.add(r.deviceSerial() + "|" + r.channel() + "|" + r.ts() + "|" + r.seq());
                got.add(r);
            }
            return new IngestResultDto(batch.size(), 0, List.of());
        }
    }

    final FakeClock clock = new FakeClock();
    final Sink sink = new Sink(clock);
    final ByteArrayOutputStream log = new ByteArrayOutputStream();

    static VirtualDevice device(String serial) {
        return new VirtualDevice(new ScenarioSpec.DeviceSpec(serial, "k", "T", Map.of()), TYPE,
                (ts, w) -> Map.of("v", 1.0), List.of(), ZONE, 0, 1);
    }

    LiveRunner runner(String... serials) {
        return new LiveRunner(Arrays.stream(serials).map(LiveRunnerTest::device).toList(), new World(1, ZONE, 0), sink,
                clock, d -> clock.now = clock.now.plus(d), new PrintStream(log, true));
    }

    /** Runs until the fake clock reaches end. */
    void runUntil(LiveRunner r, int backfillDays, Instant end) {
        r.run(backfillDays, () -> !clock.now.isAfter(end));
    }

    long count(String serial) {
        return sink.got.stream().filter(x -> x.deviceSerial().equals(serial) && x.channel().equals("v")).count();
    }

    @Test
    void sendsOneReadingPerSlot_alignedAndNeverInTheFuture() {
        runUntil(runner("A"), 0, NOW.plusSeconds(600));
        assertEquals(11, count("A"));
        assertTrue(sink.got.stream().allMatch(r -> r.ts().getEpochSecond() % 60 == 0));
    }

    @Test
    void restartResendsSameTimestamps() {
        runUntil(runner("A"), 0, NOW.plusSeconds(300));
        List<String> first = List.copyOf(sink.keys);
        sink.keys.clear();
        clock.now = NOW;
        runUntil(runner("A"), 0, NOW.plusSeconds(300));
        assertEquals(first, sink.keys);
    }

    @Test
    void backfillStartsNDaysAgo() {
        runUntil(runner("A"), 2, NOW.plusSeconds(10));
        assertEquals(Instant.parse("2026-12-22T03:00:00Z"), sink.got.get(0).ts());
        assertEquals(2 * 1440 + 1, count("A"));
        assertTrue(sink.maxBatch <= 500);
    }

    @Test
    void longBackfillReportsEachDevice() {
        runUntil(runner("A", "B"), 1, NOW);
        assertTrue(log.toString().contains("A: history sent (1 of 2 devices)"), log.toString());
        assertTrue(log.toString().contains("B: history sent (2 of 2 devices)"), log.toString());
    }

    @Test
    void outageKeepsThenDelivers() {
        Instant back = NOW.plus(Duration.ofHours(2));
        sink.fail = s -> clock.now.isBefore(back);
        runUntil(runner("A", "B"), 0, back.plusSeconds(60));
        assertEquals(122, count("A"));
        assertEquals(122, count("B"));
        assertEquals(sink.keys.size(), new HashSet<>(sink.keys).size());
    }

    @Test
    void bufferIsCapped() {
        // held readings (device offline) are what can pile up: an unreachable backend stops generation instead
        VirtualDevice offline = new VirtualDevice(new ScenarioSpec.DeviceSpec("A", "k", "T", Map.of()), TYPE,
                (ts, w) -> Map.of("v", 1.0), List.of(new ScenarioSpec.EventSpec("offline", "A",
                "2026-12-24T09:00", "2026-12-24T11:00", 1)), ZONE, 0, 1);
        LiveRunner r = new LiveRunner(List.of(offline), new World(1, ZONE, 0), sink, clock,
                d -> clock.now = clock.now.plus(d), new PrintStream(log, true));
        r.bufferCap = 10;
        runUntil(r, 0, Instant.parse("2026-12-24T04:00:30Z"));
        assertTrue(sink.got.size() <= 12, "" + sink.got.size());   // 10 held, plus the slot after the outage (value + battery)
        assertTrue(log.toString().contains("dropping the oldest"));
    }

    @Test
    void outageDuringBackfillLosesNothing() {
        Instant back = NOW.plusSeconds(120);
        sink.fail = s -> clock.now.isBefore(back);
        LiveRunner r = runner("A", "B");
        r.bufferCap = 600;
        runUntil(r, 3, back.plusSeconds(10));
        assertEquals(3 * 1440 + 3, count("A"));
        assertEquals(3 * 1440 + 3, count("B"));
    }

    @Test
    void serverErrorForOneDeviceDoesNotStarveTheOthers() {
        sink.fail = "A"::equals;
        sink.status = 500;
        LiveRunner r = runner("A", "B");
        runUntil(r, 1, NOW.plusSeconds(60));
        assertEquals(1440 + 2, count("B"));
        assertEquals(2, r.alive());
    }

    @Test
    void badKeyDropsOnlyThatDevice() {
        sink.fail = "A"::equals;
        sink.status = 401;
        LiveRunner r = runner("A", "B");
        runUntil(r, 0, NOW.plusSeconds(600));
        assertEquals(0, count("A"));
        assertEquals(11, count("B"));
        assertEquals(1, r.alive());
        assertTrue(log.toString().contains("A"));
    }

    @Test
    void stopsWhenNoDeviceIsLeft() {
        sink.fail = s -> true;
        sink.status = 401;
        LiveRunner r = runner("A");
        r.run(0, () -> true);
        assertEquals(0, r.alive());
    }

    @Test
    void clockJumpCatchesUp() {
        boolean[] jumped = {false};
        LiveRunner r = new LiveRunner(List.of(device("A")), new World(1, ZONE, 0), sink, clock, d -> {
            clock.now = clock.now.plus(jumped[0] ? d : Duration.ofHours(8));
            jumped[0] = true;
        }, new PrintStream(log, true));
        runUntil(r, 0, NOW.plus(Duration.ofHours(8)));
        assertEquals(481, count("A"));
    }
}
