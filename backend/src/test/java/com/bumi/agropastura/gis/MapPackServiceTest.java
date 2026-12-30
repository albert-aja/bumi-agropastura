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
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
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
        });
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
    void aVersionWithDotsAndSlashesFindsNothing() {
        assertThat(service().file(farm, "../indonesia")).isEmpty();
    }
}
