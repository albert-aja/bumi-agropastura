package com.bumi.agropastura.gis.terrain;

import org.junit.jupiter.api.Test;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.io.WKTReader;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class TerrainAnalyzerTest {

    @Test
    void parseAsciiGrid_andRoundTripPayload() {
        String asc = """
                ncols         5
                nrows         5
                xllcorner     107.600
                yllcorner     -6.920
                cellsize      0.001
                NODATA_value  -9999
                100 100 100 100 100
                95  95  95  95  95
                90  90  90  90  90
                85  85  85  85  85
                80  80  80  80  80
                """;
        DemGrid grid = DemGrid.parseAsciiGrid(asc.getBytes(StandardCharsets.UTF_8), 4326);
        assertEquals(5, grid.ncols());
        assertEquals(5, grid.nrows());
        assertEquals(80.0, grid.minElevation(), 1e-6);
        assertEquals(100.0, grid.maxElevation(), 1e-6);

        DemGrid restored = DemGrid.fromGridPayload(grid.toGridPayload());
        assertEquals(grid.ncols(), restored.ncols());
        assertEquals(90.0, restored.values()[2][2], 1e-6);
    }

    @Test
    void analyzeZone_southFacingSlope_computesExpectedSlopeAspect() throws Exception {
        // Uniform planar slope dropping 5 m per 100 m south -> atan(0.05) = 2.862 deg, aspect 180 (S)
        double[][] vals = new double[5][5];
        for (int r = 0; r < 5; r++) {
            for (int c = 0; c < 5; c++) {
                vals[r][c] = 100.0 - r * 5.0;
            }
        }
        DemGrid grid = new DemGrid(5, 5, 0, 0, 100, 100, 32748, -9999.0, vals);
        TerrainAnalyzer.DerivedGrids dg = TerrainAnalyzer.derive(grid);

        Geometry zone = new WKTReader().read("POLYGON ((100 100, 400 100, 400 400, 100 400, 100 100))");
        TerrainAnalyzer.ZoneTerrainMetrics m = TerrainAnalyzer.analyzeZone(dg, zone);
        assertNotNull(m);
        assertEquals("zonal_cells", m.samplingMethod());
        assertEquals(2.86, m.slopeMeanDeg().doubleValue(), 0.1);
        assertEquals("gentle", m.slopeClass());
        assertEquals("S", m.aspectCardinal());
        assertTrue(m.aspectMeanDeg().doubleValue() > 175 && m.aspectMeanDeg().doubleValue() < 185);
    }

    @Test
    void analyzeZone_smallZoneUsesCentroidBilinearFallback() throws Exception {
        double[][] vals = {
                {100, 100, 100},
                {100, 100, 100},
                {100, 100, 100}
        };
        DemGrid grid = new DemGrid(3, 3, 107.600, -6.920, 0.01, 0.01, 4326, -9999.0, vals);
        TerrainAnalyzer.DerivedGrids dg = TerrainAnalyzer.derive(grid);
        // Tiny plot far between cell centers
        Geometry tiny = new WKTReader().read(
                "POLYGON ((107.601 -6.919, 107.6012 -6.919, 107.6012 -6.9188, 107.601 -6.9188, 107.601 -6.919))");
        TerrainAnalyzer.ZoneTerrainMetrics m = TerrainAnalyzer.analyzeZone(dg, tiny);
        assertNotNull(m);
        assertEquals("centroid_bilinear", m.samplingMethod());
        assertEquals("flat", m.slopeClass());
        assertEquals("flat", m.aspectCardinal());
        assertEquals("waterlogging_prone", m.drainageClass());
    }

    @Test
    void parseCsvGrid_buildsRegularElevationGrid() {
        String csv = """
                lon,lat,elevation_m
                107.60,-6.92,700
                107.61,-6.92,705
                107.60,-6.91,710
                107.61,-6.91,715
                """;
        DemGrid g = DemGrid.parseCsvGrid(csv.getBytes(StandardCharsets.UTF_8), 4326);
        assertEquals(2, g.ncols());
        assertEquals(2, g.nrows());
        assertEquals(710.0, g.values()[0][0], 1e-6);
        assertEquals(705.0, g.values()[1][1], 1e-6);
    }
}
