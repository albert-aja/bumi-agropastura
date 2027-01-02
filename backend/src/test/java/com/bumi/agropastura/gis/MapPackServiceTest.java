package com.bumi.agropastura.gis;

import com.bumi.agropastura.gis.dto.MapPackDto;
import com.bumi.agropastura.gis.mapper.SpatialQueryDao;
import com.bumi.agropastura.gis.service.MapPackService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MapPackServiceTest {

    private final UUID farm = UUID.randomUUID();
    private final SpatialQueryDao dao = mock(SpatialQueryDao.class);
    private final List<List<String>> commands = new ArrayList<>();
    private int exit = 0;
    private int produced = 100;
    private Instant now = Instant.parse("2026-12-30T00:00:00Z");

    @TempDir
    Path tmp;
    private Path source;
    private Path dir;

    @BeforeEach
    void setUp() throws IOException {
        source = Files.write(tmp.resolve("indonesia.pmtiles"), new byte[]{1, 2, 3});
        dir = tmp.resolve("packs");
        when(dao.farmBbox(farm)).thenReturn(List.of(106.80, -0.01, 106.82, 0.01));
    }

    private MapPackService service(String src, long maxBytes) {
        return new MapPackService(dao, src, dir.toString(), "pmtiles", maxBytes, command -> {
            commands.add(command);
            try {
                Files.write(Path.of(command.get(3)), new byte[produced]);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            return exit;
        }, () -> now, Duration.ofSeconds(1));
    }

    private MapPackService service() {
        return service(source.toString(), 1000);
    }

    private List<String> files() throws IOException {
        if (!Files.exists(dir)) return List.of();
        try (Stream<Path> all = Files.list(dir)) {
            return all.map(p -> p.getFileName().toString()).toList();
        }
    }

    @Test
    void blankSourceGivesNotConfiguredAndRunsNothing() {
        MapPackDto info = service("", 1000).info(farm);

        assertThat(info.available()).isFalse();
        assertThat(info.reason()).isEqualTo("not_configured");
        assertThat(commands).isEmpty();
    }

    @Test
    void aFarmWithNoShapesGivesNoMap() {
        when(dao.farmBbox(farm)).thenReturn(null);

        assertThat(service().info(farm).reason()).isEqualTo("no_map");
        assertThat(commands).isEmpty();
    }

    @Test
    void paddingAddsTwoKilometresOnEverySide() {
        double[] box = MapPackService.padded(List.of(106.80, -0.01, 106.82, 0.01), 2);

        assertThat(box[0]).isCloseTo(106.80 - 0.018, org.assertj.core.data.Offset.offset(0.0002));
        assertThat(box[1]).isCloseTo(-0.01 - 0.018, org.assertj.core.data.Offset.offset(0.0002));
        assertThat(box[2]).isCloseTo(106.82 + 0.018, org.assertj.core.data.Offset.offset(0.0002));
        assertThat(box[3]).isCloseTo(0.01 + 0.018, org.assertj.core.data.Offset.offset(0.0002));
    }

    @Test
    void anUnchangedFarmIsCutOnce() {
        MapPackService service = service();

        MapPackDto first = service.info(farm);
        MapPackDto second = service.info(farm);

        assertThat(commands).hasSize(1);
        assertThat(second).isEqualTo(first);
        assertThat(first.available()).isTrue();
        assertThat(first.byteSize()).isEqualTo(100);
        assertThat(first.sha256()).hasSize(64);
        assertThat(first.version()).hasSize(16);
        assertThat(commands.get(0)).startsWith("pmtiles", "extract", source.toString()).contains("--maxzoom=15");
        assertThat(service.file(farm, first.version())).isPresent();
    }

    @Test
    void aChangedBoundaryOrSourceGivesANewVersionAndRemovesTheOldFile() throws IOException {
        MapPackService service = service();
        String first = service.info(farm).version();

        when(dao.farmBbox(farm)).thenReturn(List.of(106.80, -0.01, 106.90, 0.01));
        String moved = service.info(farm).version();
        Files.write(source, new byte[]{1, 2, 3, 4});
        String refreshed = service.info(farm).version();

        assertThat(List.of(first, moved, refreshed)).doesNotHaveDuplicates();
        assertThat(files()).containsExactly(farm + "-" + refreshed + ".pmtiles");
    }

    @Test
    void twoRequestsAtOnceRunOneCommand() throws InterruptedException {
        MapPackService service = service();
        Thread a = new Thread(() -> service.info(farm));
        Thread b = new Thread(() -> service.info(farm));
        a.start();
        b.start();
        a.join();
        b.join();

        assertThat(commands).hasSize(1);
    }

    @Test
    void aFailedCommandGivesFailedAndLeavesNoPartialFile() throws IOException {
        exit = 1;

        assertThat(service().info(farm).reason()).isEqualTo("failed");
        assertThat(files()).isEmpty();
    }

    @Test
    void aFileAboveMaxBytesGivesTooLargeAndIsDeleted() throws IOException {
        produced = 2000;
        MapPackService service = service();

        assertThat(service.info(farm).reason()).isEqualTo("too_large");
        assertThat(service.info(farm).reason()).isEqualTo("too_large");
        assertThat(files()).isEmpty();
        assertThat(commands).hasSize(1);
    }

    @Test
    void aFailedCutIsNotRepeatedForAFewMinutes() {
        exit = 1;
        MapPackService service = service();

        service.info(farm);
        assertThat(service.info(farm).reason()).isEqualTo("failed");
        assertThat(commands).hasSize(1);

        now = now.plusSeconds(301);
        exit = 0;
        assertThat(service.info(farm).available()).isTrue();
        assertThat(commands).hasSize(2);
    }

    @Test
    void onlyTwoFarmsAreCutAtOnce() throws InterruptedException {
        CountDownLatch running = new CountDownLatch(2);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger runs = new AtomicInteger();
        List<UUID> farms = List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        farms.forEach(f -> when(dao.farmBbox(f)).thenReturn(List.of(106.80, -0.01, 106.82, 0.01)));
        MapPackService service = new MapPackService(dao, source.toString(), dir.toString(), "pmtiles", 1000, command -> {
            runs.incrementAndGet();
            running.countDown();
            try {
                release.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return 1;
        }, () -> now, Duration.ofMillis(50));

        Thread a = new Thread(() -> service.info(farms.get(0)));
        Thread b = new Thread(() -> service.info(farms.get(1)));
        a.start();
        b.start();
        assertThat(running.await(5, TimeUnit.SECONDS)).isTrue();

        assertThat(service.info(farms.get(2)).reason()).isEqualTo("failed");
        assertThat(runs).hasValue(2);
        release.countDown();
        a.join();
        b.join();
        // the busy answer was not remembered as a failure of that farm
        service.info(farms.get(2));
        assertThat(runs).hasValue(3);
    }

    @Test
    void aVersionWithDotsAndSlashesFindsNothing() {
        assertThat(service().file(farm, "../indonesia")).isEmpty();
    }

    @Test
    void farAwayShapeExceedsMaxSpanAndRunsNothing() {
        // 2 degrees apart near the equator is ~222 km > default 100 km max span.
        when(dao.farmBbox(farm)).thenReturn(List.of(106.0, -0.01, 108.0, 0.01));

        MapPackDto info = service().info(farm);

        assertThat(info.available()).isFalse();
        assertThat(info.reason()).isEqualTo("too_large");
        assertThat(commands).isEmpty();
    }

    @Test
    void isBoxWithinLimitRejectsInvalidOrOversizedBoxes() {
        assertThat(MapPackService.isBoxWithinLimit(new double[]{106.8, -6.2, 106.9, -6.1}, 50)).isTrue();
        assertThat(MapPackService.isBoxWithinLimit(new double[]{106.0, -6.2, 108.0, -6.1}, 100)).isFalse();
        assertThat(MapPackService.isBoxWithinLimit(new double[]{Double.NaN, -6.2, 106.9, -6.1}, 100)).isFalse();
        assertThat(MapPackService.isBoxWithinLimit(null, 100)).isFalse();
    }
}
