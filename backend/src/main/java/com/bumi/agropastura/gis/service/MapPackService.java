package com.bumi.agropastura.gis.service;

import com.bumi.agropastura.gis.dto.MapPackDto;
import com.bumi.agropastura.gis.mapper.SpatialQueryDao;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.stream.Stream;

/** One offline base map file per farm, cut from a regional pmtiles file on first request. */
@Service
public class MapPackService {

    private static final Logger log = LoggerFactory.getLogger(MapPackService.class);
    private static final int PADDING_KM = 2;
    private static final double DEFAULT_MAX_SPAN_KM = 100.0;
    private static final Duration RETRY_AFTER = Duration.ofMinutes(5);
    private static final int CUTS_AT_ONCE = 2;

    private final SpatialQueryDao dao;
    private final String source;
    private final Path dir;
    private final String tool;
    private final long maxBytes;
    private final double maxSpanKm;
    private final Runner runner;
    private final Map<UUID, Object> locks = new ConcurrentHashMap<>();
    /** Keyed by file name, which holds the version, so a changed farm never reuses an old answer. */
    private final Map<String, MapPackDto> known = new ConcurrentHashMap<>();
    private final Set<Process> activeProcesses = ConcurrentHashMap.newKeySet();

    private final Map<String, Instant> failedUntil = new ConcurrentHashMap<>();
    private final Semaphore cuts = new Semaphore(CUTS_AT_ONCE);
    private final Supplier<Instant> clock;
    private final Duration busyWait;

    public interface Runner {
        int run(List<String> command);
    }

    @Autowired
    public MapPackService(SpatialQueryDao dao,
                          @Value("${bumi.map-packs.source:}") String source,
                          @Value("${bumi.map-packs.dir:data/map-packs}") String dir,
                          @Value("${bumi.map-packs.tool:pmtiles}") String tool,
                          @Value("${bumi.map-packs.max-bytes:104857600}") long maxBytes,
                          @Value("${bumi.map-packs.max-span-km:100}") double maxSpanKm) {
        this.clock = Instant::now;
        this.busyWait = Duration.ofSeconds(10);
        this.dao = dao;
        this.source = source.strip();
        this.dir = Path.of(dir);
        this.tool = tool;
        this.maxBytes = maxBytes;
        this.maxSpanKm = maxSpanKm;
        this.runner = this::execute;
    }

    public MapPackService(SpatialQueryDao dao, String source, String dir, String tool, long maxBytes, Runner runner,
                          Supplier<Instant> clock, Duration busyWait) {
        this(dao, source, dir, tool, maxBytes, DEFAULT_MAX_SPAN_KM, runner, clock, busyWait);
    }

    public MapPackService(SpatialQueryDao dao, String source, String dir, String tool, long maxBytes, double maxSpanKm,
                          Runner runner, Supplier<Instant> clock, Duration busyWait) {
        this.clock = clock;
        this.busyWait = busyWait;
        this.dao = dao;
        this.source = source.strip();
        this.dir = Path.of(dir);
        this.tool = tool;
        this.maxBytes = maxBytes;
        this.maxSpanKm = maxSpanKm;
        this.runner = runner;
    }

    public MapPackDto info(UUID farmId) {
        if (source.isEmpty()) return MapPackDto.unavailable("not_configured");
        List<Double> bbox = dao.farmBbox(farmId);
        if (bbox == null) return MapPackDto.unavailable("no_map");
        synchronized (locks.computeIfAbsent(farmId, id -> new Object())) {
            try {
                return cut(farmId, padded(bbox, PADDING_KM));
            } catch (IOException | UncheckedIOException e) {
                log.warn("map pack for farm {} failed", farmId, e);
                return MapPackDto.unavailable("failed");
            }
        }
    }

    public Optional<Path> file(UUID farmId, String version) {
        if (!version.matches("[0-9a-f]{16}")) return Optional.empty();
        Path file = dir.resolve(farmId + "-" + version + ".pmtiles");
        return Files.isRegularFile(file) ? Optional.of(file) : Optional.empty();
    }

    /** [west, south, east, north] grown by km on every side. */
    public static double[] padded(List<Double> bbox, double km) {
        double lat = km / 111.32;
        double lon = lat / Math.max(0.01, Math.cos(Math.toRadians((bbox.get(1) + bbox.get(3)) / 2)));
        return new double[]{bbox.get(0) - lon, bbox.get(1) - lat, bbox.get(2) + lon, bbox.get(3) + lat};
    }

    private MapPackDto cut(UUID farmId, double[] box) throws IOException {
        Path from = Path.of(source);
        if (!Files.isRegularFile(from)) return MapPackDto.unavailable("failed");
        String bounds = String.format(Locale.ROOT, "%.6f,%.6f,%.6f,%.6f", box[0], box[1], box[2], box[3]);
        MessageDigest digest = sha256();
        digest.update((bounds + "|" + Files.size(from) + "|" + Files.getLastModifiedTime(from).toMillis())
                .getBytes(StandardCharsets.UTF_8));
        String version = HexFormat.of().formatHex(digest.digest()).substring(0, 16);
        String name = farmId + "-" + version + ".pmtiles";
        Path file = dir.resolve(name);

        MapPackDto cached = known.get(name);
        if (cached != null && (!cached.available() || Files.isRegularFile(file))) return cached;

        if (!isBoxWithinLimit(box, maxSpanKm)) {
            log.warn("map pack bbox for farm {} exceeds max span {} km", farmId, maxSpanKm);
            MapPackDto tooLarge = MapPackDto.unavailable("too_large");
            known.put(name, tooLarge);
            return tooLarge;
        }

        if (!Files.isRegularFile(file)) {
            // without this every phone that opens the map would start the same slow cut again
            Instant retry = failedUntil.get(name);
            if (retry != null && clock.get().isBefore(retry)) return MapPackDto.unavailable("failed");
            if (!acquireCut()) return MapPackDto.unavailable("failed");
            Path part = dir.resolve(name + ".part");
            try {
                Files.createDirectories(dir);
                int exit = runner.run(List.of(tool, "extract", source, part.toString(),
                        "--bbox=" + bounds, "--maxzoom=15"));
                if (exit != 0 || !Files.isRegularFile(part)) {
                    failedUntil.put(name, clock.get().plus(RETRY_AFTER));
                    return MapPackDto.unavailable("failed");
                }
                if (Files.size(part) > maxBytes) {
                    MapPackDto tooLarge = MapPackDto.unavailable("too_large");
                    known.put(name, tooLarge);
                    return tooLarge;
                }
                Files.move(part, file, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                cuts.release();
                Files.deleteIfExists(part);
            }
            removeOthers(farmId, name);
        }
        MapPackDto info = new MapPackDto(true, null, version, Files.size(file), hashOf(file));
        known.put(name, info);
        return info;
    }

    private boolean acquireCut() {
        try {
            return cuts.tryAcquire(busyWait.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private void removeOthers(UUID farmId, String keep) throws IOException {
        try (Stream<Path> files = Files.list(dir)) {
            for (Path old : files.toList()) {
                String name = old.getFileName().toString();
                if (name.startsWith(farmId.toString()) && !name.equals(keep)) {
                    Files.deleteIfExists(old);
                    known.remove(name);
                }
            }
        }
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String hashOf(Path file) throws IOException {
        MessageDigest digest = sha256();
        try (InputStream in = new DigestInputStream(Files.newInputStream(file), digest)) {
            in.transferTo(java.io.OutputStream.nullOutputStream());
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    /** True when the [west, south, east, north] box is finite and within maxSpanKm on both axes. */
    public static boolean isBoxWithinLimit(double[] box, double maxSpanKm) {
        if (box == null || box.length != 4 || maxSpanKm <= 0) return false;
        double west = box[0], south = box[1], east = box[2], north = box[3];
        if (!Double.isFinite(west) || !Double.isFinite(south) || !Double.isFinite(east) || !Double.isFinite(north)) {
            return false;
        }
        double heightKm = (north - south) * 111.32;
        double widthKm = (east - west) * 111.32 * Math.max(0.01, Math.cos(Math.toRadians((south + north) / 2)));
        return heightKm >= 0 && widthKm >= 0 && heightKm <= maxSpanKm && widthKm <= maxSpanKm;
    }

    /** Stops any running pmtiles extract subprocesses cleanly on server shutdown. */
    @PreDestroy
    public void destroyActiveProcesses() {
        for (Process process : activeProcesses) {
            try {
                if (process.isAlive()) {
                    process.destroyForcibly();
                }
            } finally {
                activeProcesses.remove(process);
            }
        }
    }

    /** Argument list, never a shell string; output is discarded so a chatty tool cannot block. */
    private int execute(List<String> command) {
        Process process = null;
        try {
            process = new ProcessBuilder(command)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start();
            activeProcesses.add(process);
            if (!process.waitFor(60, TimeUnit.SECONDS)) {
                process.destroyForcibly().waitFor(5, TimeUnit.SECONDS);
                return -1;
            }
            return process.exitValue();
        } catch (IOException e) {
            log.warn("map pack tool could not run", e);
            return -1;
        } catch (InterruptedException e) {
            if (process != null && process.isAlive()) {
                process.destroyForcibly();
            }
            Thread.currentThread().interrupt();
            return -1;
        } finally {
            if (process != null) {
                activeProcesses.remove(process);
            }
        }
    }
}
