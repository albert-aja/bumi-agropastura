package com.bumi.agropastura.simulator.farm;

import com.bumi.agropastura.simulator.IngestException;
import com.bumi.agropastura.simulator.IngestResultDto;
import com.bumi.agropastura.simulator.IngestSink;
import com.bumi.agropastura.simulator.SimReading;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.function.BooleanSupplier;

/**
 * Sends readings stamped with the current time until stopped. Slots are multiples of each device's interval since the
 * epoch, so a restart produces the same keys and the backend drops them as duplicates.
 */
public final class LiveRunner {
    private static final int MAX_BATCH = 500;
    private static final Duration POLL = Duration.ofSeconds(5);

    @FunctionalInterface
    public interface Sleeper {
        void sleep(Duration d) throws InterruptedException;
    }

    private static final class Feed {
        final VirtualDevice device;
        final List<SimReading> pending = new ArrayList<>();
        Instant next;
        int sinceFlush;
        boolean warned;

        Feed(VirtualDevice device) {
            this.device = device;
        }
    }

    private enum Flush { OK, RETRY, DROP }

    private final List<Feed> feeds = new ArrayList<>();
    private final World world;
    private final IngestSink sink;
    private final Clock clock;
    private final Sleeper sleeper;
    private final PrintStream out;
    private final Path stateFile;
    int bufferCap = 20_000;
    private boolean down;            // the backend failed in this pass: keep the readings, try again next pass
    private boolean lost;
    private int accepted, duplicates, rejected;

    public LiveRunner(List<VirtualDevice> devices, World world, IngestSink sink, Clock clock, Sleeper sleeper,
                      PrintStream out) {
        this(devices, world, sink, clock, sleeper, out, null);
    }

    public LiveRunner(List<VirtualDevice> devices, World world, IngestSink sink, Clock clock, Sleeper sleeper,
                      PrintStream out, Path stateFile) {
        devices.forEach(d -> feeds.add(new Feed(d)));
        this.world = world;
        this.sink = sink;
        this.clock = clock;
        this.sleeper = sleeper;
        this.out = out;
        this.stateFile = stateFile;
    }

    /** Devices still sending; a device whose key is refused is removed. */
    public int alive() {
        return feeds.size();
    }

    public void run(int backfillDays, BooleanSupplier keepRunning) {
        Instant from = clock.instant().minus(Duration.ofDays(backfillDays));
        SimulatorState loaded = stateFile == null ? SimulatorState.empty() : SimulatorState.load(stateFile, out::println);
        for (Feed f : feeds) {
            long step = f.device.intervalS();
            SimulatorState.DeviceState st = loaded.devices().get(f.device.serial());
            if (st != null) {
                f.device.restoreState(st);
                f.next = st.nextSlot() != null ? st.nextSlot()
                        : Instant.ofEpochSecond(Math.floorDiv(from.getEpochSecond(), step) * step);
            } else {
                f.next = Instant.ofEpochSecond(Math.floorDiv(from.getEpochSecond(), step) * step);
            }
        }
        if (stateFile != null && !loaded.devices().isEmpty()) {
            out.println("restored simulator state for " + loaded.devices().size() + " devices from " + stateFile);
        }
        while (keepRunning.getAsBoolean() && !feeds.isEmpty()) {
            Instant now = clock.instant();
            pass(now);
            saveState(now);
            try {
                sleeper.sleep(POLL);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private void saveState(Instant now) {
        if (stateFile == null) return;
        Map<String, SimulatorState.DeviceState> snapshot = new LinkedHashMap<>();
        for (Feed f : feeds) {
            snapshot.put(f.device.serial(), f.device.snapshotState(f.next));
        }
        try {
            SimulatorState.save(stateFile, new SimulatorState(SimulatorState.CURRENT_VERSION, now, snapshot));
        } catch (IOException e) {
            out.println("warning: failed to save simulator state to " + stateFile + ": " + e.getMessage());
        }
    }

    private void pass(Instant now) {
        down = false;
        accepted = duplicates = rejected = 0;
        int done = 0, total = feeds.size();
        for (Iterator<Feed> it = feeds.iterator(); it.hasNext(); ) {
            Feed f = it.next();
            // the backlog of an earlier failure goes first: nothing new is generated until it is accepted
            Flush result = flush(f, now);
            boolean history = f.next.isBefore(now.minus(Duration.ofHours(1)));   // backfill, or waking after a sleep
            // while sending fails nothing new is generated: the slots can be computed later, so nothing is lost
            while (result == Flush.OK && !down && !f.next.isAfter(now)) {
                List<SimReading> readings = f.device.tick(f.next, world);
                f.next = f.next.plusSeconds(f.device.intervalS());
                f.pending.addAll(readings);
                f.sinceFlush += readings.size();
                trim(f);
                if (f.sinceFlush >= MAX_BATCH) result = flush(f, now);   // during a long catch-up, send as we go
            }
            if (result == Flush.OK) result = flush(f, now);
            if (result == Flush.DROP) it.remove();
            done++;
            if (history && result == Flush.OK && !down) {
                out.println(f.device.serial() + ": history sent (" + done + " of " + total + " devices)");
            }
        }
        if (lost && !down && accepted + duplicates > 0) {
            lost = false;
            out.println(now + " reconnected");
        }
        if (accepted + duplicates + rejected > 0) {
            out.printf("%s accepted: %d, duplicates: %d, rejected: %d%n", now, accepted, duplicates, rejected);
        }
    }

    private void trim(Feed f) {
        int extra = f.pending.size() - bufferCap;
        if (extra <= 0) return;
        f.pending.subList(0, extra).clear();
        if (!f.warned) {
            f.warned = true;
            out.println(f.device.serial() + ": buffer full, dropping the oldest readings");
        }
    }

    /** Sends everything due. DROP when the backend refuses this device for good. */
    private Flush flush(Feed f, Instant now) {
        f.sinceFlush = 0;
        if (down) return Flush.RETRY;
        List<SimReading> due = new ArrayList<>(), held = new ArrayList<>();
        for (SimReading r : f.pending) (r.deliverAt().isAfter(now) ? held : due).add(r);
        int sent = 0;
        Flush result = Flush.OK;
        try {
            while (sent < due.size()) {
                List<SimReading> batch = due.subList(sent, Math.min(sent + MAX_BATCH, due.size()));
                IngestResultDto res = sink.send(f.device.serial(), f.device.key(), List.copyOf(batch));
                accepted += res.accepted();
                duplicates += res.duplicates();
                rejected += res.rejected().size();
                if (!res.rejected().isEmpty()) out.println(f.device.serial() + " rejected: " + res.rejected());
                sent += batch.size();
            }
        } catch (IngestException e) {
            if (e.status() >= 400 && e.status() < 500) {
                out.println(f.device.serial() + " stopped: " + e.getMessage());
                return Flush.DROP;
            }
            result = Flush.RETRY;
            down = e.status() == 0;                // unreachable; a 5xx may concern this device alone
            if (!lost) {
                lost = true;
                out.println(now + " connection lost, keeping readings: " + e.getMessage());
            }
        }
        f.pending.clear();
        f.pending.addAll(due.subList(sent, due.size()));
        f.pending.addAll(held);
        f.pending.sort(Comparator.comparing(SimReading::ts));
        return result;
    }
}
