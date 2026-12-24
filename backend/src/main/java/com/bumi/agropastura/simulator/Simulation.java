package com.bumi.agropastura.simulator;

import com.bumi.agropastura.simulator.farm.FarmEngine;
import com.bumi.agropastura.simulator.generators.*;

import java.time.Instant;
import java.util.*;

/** Pure, deterministic simulation: only SplittableRandom(seed), no wall clock, no I/O. */
public final class Simulation {
    private Simulation() {
    }

    public static List<SimReading> run(ScenarioSpec s) {
        if (s.farm()) return FarmEngine.run(s);
        GenContext c = new GenContext(s);
        double[] rain = null;
        List<SimReading> all = new ArrayList<>();
        // weather first so soil probes can use the first weather station's rain
        for (ScenarioSpec.DeviceSpec d : s.devices()) {
            if (d.type().equals("WEATHER_STATION")) {
                List<SimReading> out = new ArrayList<>();
                WeatherGenerator.Output o = WeatherGenerator.generate(d, c, out);
                if (rain == null) rain = o.rainPerStep();
                all.addAll(finish(d, out, c));
            }
        }
        for (ScenarioSpec.DeviceSpec d : s.devices()) {
            List<SimReading> out = new ArrayList<>();
            switch (d.type()) {
                case "SOIL_PROBE" -> SoilProbeGenerator.generate(d, c, rain, out);
                case "FLOW_METER" -> FlowMeterGenerator.generate(d, c, out);
                default -> {
                    continue;
                }
            }
            all.addAll(finish(d, out, c));
        }
        all.sort(Comparator.comparing(SimReading::deliverAt).thenComparing(SimReading::deviceSerial)
                .thenComparing(SimReading::channel).thenComparing(SimReading::ts));
        return all;
    }

    /**
     * Applies silence/late, then sets seq to the reading's index among the device's readings with the same
     * (channel, ts) - in practice always 0. seq is part of the ingest dedupe key (device, channel, ts, seq), so it must
     * not be a running counter: a silence window would shift every later key, and a re-run of another scenario on the
     * same devices and dates must hit the same keys (reported as duplicates, never stored twice).
     */
    private static List<SimReading> finish(ScenarioSpec.DeviceSpec d, List<SimReading> raw, GenContext c) {
        List<GenContext.Window> silence = c.windows(d.serial(), "silence");
        List<GenContext.Window> late = c.windows(d.serial(), "late");
        List<SimReading> kept = new ArrayList<>();
        for (SimReading r : raw) {
            if (GenContext.inAny(silence, r.ts())) continue;
            Instant deliver = r.ts();
            for (GenContext.Window w : late) if (w.contains(r.ts())) deliver = w.to();
            kept.add(new SimReading(r.deviceSerial(), r.channel(), r.ts(), r.value(), r.unit(), 0, deliver));
        }
        kept.sort(Comparator.comparing(SimReading::ts).thenComparing(SimReading::channel));
        List<SimReading> out = new ArrayList<>(kept.size());
        Map<String, Integer> next = new HashMap<>();
        for (SimReading r : kept) {
            int seq = next.merge(r.channel() + "|" + r.ts(), 1, Integer::sum) - 1;
            out.add(new SimReading(r.deviceSerial(), r.channel(), r.ts(), r.value(), r.unit(), seq, r.deliverAt()));
        }
        return out;
    }
}
