package com.bumi.agropastura.gis.terrain;

import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.Point;
import org.locationtech.jts.geom.prep.PreparedGeometry;
import org.locationtech.jts.geom.prep.PreparedGeometryFactory;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

/**
 * Pure terrain analysis engine: Horn (1981) 3x3 slope & aspect, D8 flow accumulation,
 * and Topographic Wetness Index (TWI).
 * Drainage and runoff classes are agronomic terrain heuristics — NOT full hydrodynamic modeling.
 */
public final class TerrainAnalyzer {

    private static final GeometryFactory GF = new GeometryFactory();
    private static final int[] DR = {-1, -1, 0, 1, 1, 1, 0, -1};
    private static final int[] DC = {0, 1, 1, 1, 0, -1, -1, -1};
    private static final double MIN_TAN_SLOPE = 0.005; // clamps flat cells in TWI to avoid division by zero

    private TerrainAnalyzer() {}

    /** Precomputes derivative grids (slope, aspect, D8 flow accumulation, TWI) once per DEM run. */
    public static DerivedGrids derive(DemGrid grid) {
        int rows = grid.nrows();
        int cols = grid.ncols();
        double dxM = Math.max(0.1, grid.cellWidthMeters());
        double dyM = Math.max(0.1, grid.cellHeightMeters());
        double cellArea = dxM * dyM;

        double[][] slopeDeg = new double[rows][cols];
        double[][] aspectDeg = new double[rows][cols];
        double[][] flowAccM2 = new double[rows][cols];
        double[][] twi = new double[rows][cols];

        for (int r = 0; r < rows; r++) {
            Arrays.fill(slopeDeg[r], Double.NaN);
            Arrays.fill(aspectDeg[r], Double.NaN);
            Arrays.fill(twi[r], Double.NaN);
        }

        // 1. Horn (1981) 3x3 finite-difference slope & aspect (clamped at grid edges)
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                if (!grid.isValid(r, c)) continue;
                double z = grid.values()[r][c];
                double a = sampleClamped(grid, r - 1, c - 1, z);
                double b = sampleClamped(grid, r - 1, c,     z);
                double cc = sampleClamped(grid, r - 1, c + 1, z);
                double d = sampleClamped(grid, r,     c - 1, z);
                double f = sampleClamped(grid, r,     c + 1, z);
                double g = sampleClamped(grid, r + 1, c - 1, z);
                double h = sampleClamped(grid, r + 1, c,     z);
                double i = sampleClamped(grid, r + 1, c + 1, z);

                double dzdx = ((cc + 2 * f + i) - (a + 2 * d + g)) / (8.0 * dxM);
                double dzdy = ((g + 2 * h + i) - (a + 2 * b + cc)) / (8.0 * dyM); // +row is south
                double slopeRad = Math.atan(Math.hypot(dzdx, dzdy));
                slopeDeg[r][c] = Math.toDegrees(slopeRad);

                if (slopeDeg[r][c] < 0.05) {
                    aspectDeg[r][c] = -1.0; // flat
                } else {
                    // Downhill vector is (-dzdx east, -dzdy south) => north component is +dzdy
                    double deg = Math.toDegrees(Math.atan2(-dzdx, dzdy));
                    aspectDeg[r][c] = (deg + 360.0) % 360.0;
                }
            }
        }

        // 2. D8 steepest-descent flow accumulation (top-down elevation sort)
        int[][] downR = new int[rows][cols];
        int[][] downC = new int[rows][cols];
        int[][] accCells = new int[rows][cols];
        List<int[]> order = new ArrayList<>(rows * cols);
        for (int r = 0; r < rows; r++) {
            Arrays.fill(downR[r], -1);
            Arrays.fill(downC[r], -1);
            for (int c = 0; c < cols; c++) {
                if (!grid.isValid(r, c)) continue;
                accCells[r][c] = 1;
                order.add(new int[]{r, c});
                double z = grid.values()[r][c];
                double maxDrop = 0.0;
                int br = -1, bc = -1;
                for (int k = 0; k < 8; k++) {
                    int nr = r + DR[k];
                    int nc = c + DC[k];
                    if (!grid.isValid(nr, nc)) continue;
                    double dist = Math.hypot(DC[k] * dxM, DR[k] * dyM);
                    double drop = (z - grid.values()[nr][nc]) / dist;
                    if (drop > maxDrop) {
                        maxDrop = drop;
                        br = nr;
                        bc = nc;
                    }
                }
                downR[r][c] = br;
                downC[r][c] = bc;
            }
        }

        order.sort((p1, p2) -> Double.compare(grid.values()[p2[0]][p2[1]], grid.values()[p1[0]][p1[1]]));
        for (int[] cell : order) {
            int r = cell[0], c = cell[1];
            int nr = downR[r][c], nc = downC[r][c];
            if (nr >= 0 && nc >= 0) {
                accCells[nr][nc] += accCells[r][c];
            }
        }

        // 3. Contributing area & TWI = ln(a / tan(beta))
        double flowWidth = (dxM + dyM) * 0.5;
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                if (!grid.isValid(r, c)) continue;
                flowAccM2[r][c] = accCells[r][c] * cellArea;
                double specificArea = flowAccM2[r][c] / flowWidth;
                double tanBeta = Math.max(MIN_TAN_SLOPE, Math.tan(Math.toRadians(slopeDeg[r][c])));
                twi[r][c] = Math.log(specificArea / tanBeta);
            }
        }

        return new DerivedGrids(grid, slopeDeg, aspectDeg, flowAccM2, twi);
    }

    public static ZoneTerrainMetrics analyzeZone(DerivedGrids dg, Geometry zoneGeom4326) {
        DemGrid grid = dg.grid();
        PreparedGeometry prepared = PreparedGeometryFactory.prepare(zoneGeom4326);

        double elevMin = Double.POSITIVE_INFINITY;
        double elevMax = Double.NEGATIVE_INFINITY;
        double elevSum = 0;
        double slopeSum = 0;
        double slopeMax = 0;
        double twiSum = 0;
        double twiMax = Double.NEGATIVE_INFINITY;
        double flowMax = 0;
        double sinSum = 0;
        double cosSum = 0;
        int aspectCount = 0;
        int count = 0;

        for (int r = 0; r < grid.nrows(); r++) {
            double y = grid.cellCenterY(r);
            for (int c = 0; c < grid.ncols(); c++) {
                if (!grid.isValid(r, c)) continue;
                double x = grid.cellCenterX(c);
                if (!prepared.covers(GF.createPoint(new Coordinate(x, y)))) continue;

                double z = grid.values()[r][c];
                double sl = dg.slopeDeg()[r][c];
                double asp = dg.aspectDeg()[r][c];
                double tw = dg.twi()[r][c];
                double fl = dg.flowAccM2()[r][c];

                elevMin = Math.min(elevMin, z);
                elevMax = Math.max(elevMax, z);
                elevSum += z;
                slopeSum += sl;
                slopeMax = Math.max(slopeMax, sl);
                twiSum += tw;
                twiMax = Math.max(twiMax, tw);
                flowMax = Math.max(flowMax, fl);
                if (asp >= 0) {
                    sinSum += Math.sin(Math.toRadians(asp));
                    cosSum += Math.cos(Math.toRadians(asp));
                    aspectCount++;
                }
                count++;
            }
        }

        String method = "zonal_cells";
        if (count == 0) {
            Point centroid = zoneGeom4326.getCentroid();
            double cx = centroid.getX();
            double cy = centroid.getY();
            double z = grid.sampleBilinear(cx, cy);
            if (!Double.isFinite(z)) {
                return null; // zone lies outside DEM coverage
            }
            int nr = nearestRow(grid, cy);
            int nc = nearestCol(grid, cx);
            double sl = Double.isFinite(dg.slopeDeg()[nr][nc]) ? dg.slopeDeg()[nr][nc] : 0.0;
            double asp = Double.isFinite(dg.aspectDeg()[nr][nc]) ? dg.aspectDeg()[nr][nc] : -1.0;
            double tw = Double.isFinite(dg.twi()[nr][nc]) ? dg.twi()[nr][nc] : 0.0;
            double fl = dg.flowAccM2()[nr][nc];

            elevMin = elevMax = elevSum = z;
            slopeSum = slopeMax = sl;
            twiSum = twiMax = tw;
            flowMax = fl;
            if (asp >= 0) {
                sinSum = Math.sin(Math.toRadians(asp));
                cosSum = Math.cos(Math.toRadians(asp));
                aspectCount = 1;
            }
            count = 1;
            method = "centroid_bilinear";
        }

        double elevMean = elevSum / count;
        double relief = elevMax - elevMin;
        double slopeMean = slopeSum / count;
        double slopePct = Math.tan(Math.toRadians(slopeMean)) * 100.0;
        double twiMean = twiSum / count;

        Double aspectMean = null;
        if (aspectCount > 0 && Math.hypot(sinSum, cosSum) > 1e-6) {
            aspectMean = (Math.toDegrees(Math.atan2(sinSum, cosSum)) + 360.0) % 360.0;
        }

        return new ZoneTerrainMetrics(
                bd(elevMin, 3),
                bd(elevMax, 3),
                bd(elevMean, 3),
                bd(relief, 3),
                bd(slopeMean, 3),
                bd(slopeMax, 3),
                bd(slopePct, 3),
                classifySlope(slopeMean),
                aspectMean == null ? null : bd(aspectMean, 2),
                cardinalAspect(aspectMean),
                bd(twiMean, 3),
                bd(twiMax, 3),
                bd(flowMax, 2),
                classifyDrainage(twiMean, slopeMean),
                classifyRunoffRisk(slopeMean, relief, twiMean),
                count,
                method
        );
    }

    public static String classifySlope(double meanDeg) {
        if (meanDeg < 2.0) return "flat";
        if (meanDeg < 5.0) return "gentle";
        if (meanDeg < 10.0) return "moderate";
        if (meanDeg < 20.0) return "steep";
        return "very_steep";
    }

    public static String cardinalAspect(Double deg) {
        if (deg == null || !Double.isFinite(deg) || deg < 0) return "flat";
        String[] sectors = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};
        int idx = (int) Math.floor(((deg + 22.5) % 360.0) / 45.0);
        return sectors[idx];
    }

    public static String classifyDrainage(double twiMean, double slopeMeanDeg) {
        if (twiMean >= 10.0 && slopeMeanDeg < 2.0) return "waterlogging_prone";
        if (twiMean >= 8.0 && slopeMeanDeg < 4.0) return "imperfectly_drained";
        if (twiMean >= 6.0) return "moderately_drained";
        return "well_drained";
    }

    public static String classifyRunoffRisk(double slopeMeanDeg, double reliefM, double twiMean) {
        if (slopeMeanDeg >= 15.0) return "very_high";
        if (slopeMeanDeg >= 8.0 || reliefM >= 25.0) return "high";
        if (slopeMeanDeg >= 3.0 || twiMean >= 9.0) return "moderate";
        return "low";
    }

    private static double sampleClamped(DemGrid grid, int r, int c, double fallback) {
        int cr = Math.max(0, Math.min(grid.nrows() - 1, r));
        int cc = Math.max(0, Math.min(grid.ncols() - 1, c));
        return grid.isValid(cr, cc) ? grid.values()[cr][cc] : fallback;
    }

    private static int nearestRow(DemGrid grid, double y) {
        int r = (int) Math.round(((grid.yllCorner() + (grid.nrows() - 0.5) * grid.cellSizeY()) - y) / grid.cellSizeY());
        return Math.max(0, Math.min(grid.nrows() - 1, r));
    }

    private static int nearestCol(DemGrid grid, double x) {
        int c = (int) Math.round((x - (grid.xllCorner() + 0.5 * grid.cellSizeX())) / grid.cellSizeX());
        return Math.max(0, Math.min(grid.ncols() - 1, c));
    }

    private static BigDecimal bd(double v, int scale) {
        return Double.isFinite(v) ? BigDecimal.valueOf(v).setScale(scale, RoundingMode.HALF_UP) : null;
    }

    public record DerivedGrids(
            DemGrid grid,
            double[][] slopeDeg,
            double[][] aspectDeg,
            double[][] flowAccM2,
            double[][] twi
    ) {}

    public record ZoneTerrainMetrics(
            BigDecimal elevationMinM,
            BigDecimal elevationMaxM,
            BigDecimal elevationMeanM,
            BigDecimal elevationReliefM,
            BigDecimal slopeMeanDeg,
            BigDecimal slopeMaxDeg,
            BigDecimal slopeMeanPct,
            String slopeClass,
            BigDecimal aspectMeanDeg,
            String aspectCardinal,
            BigDecimal twiMean,
            BigDecimal twiMax,
            BigDecimal flowAccumulationMax,
            String drainageClass,
            String runoffRiskClass,
            int sampleCount,
            String samplingMethod
    ) {}
}
