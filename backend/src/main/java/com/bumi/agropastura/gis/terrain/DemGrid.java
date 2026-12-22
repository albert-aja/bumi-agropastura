package com.bumi.agropastura.gis.terrain;

import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Immutable regular raster elevation grid (row 0 = northernmost row, col 0 = westernmost col).
 * Supports Esri ASCII Grid (.asc) and regular lon,lat,elevation_m CSV grids with strict size caps.
 */
public record DemGrid(
        int ncols,
        int nrows,
        double xllCorner,
        double yllCorner,
        double cellSizeX,
        double cellSizeY,
        int srid,
        double noData,
        double[][] values
) {
    public static final int MAX_CELLS = 250_000;
    public static final double DEFAULT_NODATA = -9999.0;

    public double minX() {
        return xllCorner;
    }

    public double maxX() {
        return xllCorner + ncols * cellSizeX;
    }

    public double minY() {
        return yllCorner;
    }

    public double maxY() {
        return yllCorner + nrows * cellSizeY;
    }

    public double cellCenterX(int col) {
        return xllCorner + (col + 0.5) * cellSizeX;
    }

    public double cellCenterY(int row) {
        return yllCorner + (nrows - row - 0.5) * cellSizeY;
    }

    public boolean isValid(int row, int col) {
        if (row < 0 || row >= nrows || col < 0 || col >= ncols) return false;
        double v = values[row][col];
        return Double.isFinite(v) && Math.abs(v - noData) > 1e-6;
    }

    public double minElevation() {
        double min = Double.POSITIVE_INFINITY;
        for (int r = 0; r < nrows; r++) {
            for (int c = 0; c < ncols; c++) {
                if (isValid(r, c) && values[r][c] < min) min = values[r][c];
            }
        }
        return Double.isFinite(min) ? min : Double.NaN;
    }

    public double maxElevation() {
        double max = Double.NEGATIVE_INFINITY;
        for (int r = 0; r < nrows; r++) {
            for (int c = 0; c < ncols; c++) {
                if (isValid(r, c) && values[r][c] > max) max = values[r][c];
            }
        }
        return Double.isFinite(max) ? max : Double.NaN;
    }

    /** Approximates local cell spacing in meters (accounts for cos(lat) when srid == 4326). */
    public double cellWidthMeters() {
        if (srid == 4326) {
            double midLat = (minY() + maxY()) * 0.5;
            return cellSizeX * 111_320.0 * Math.max(0.1, Math.cos(Math.toRadians(midLat)));
        }
        return cellSizeX;
    }

    public double cellHeightMeters() {
        return srid == 4326 ? cellSizeY * 110_574.0 : cellSizeY;
    }

    /** Bilinear elevation interpolation at (x, y) in grid CRS; returns NaN if outside grid bounds. */
    public double sampleBilinear(double x, double y) {
        double fx = (x - (xllCorner + 0.5 * cellSizeX)) / cellSizeX;
        double fy = ((yllCorner + (nrows - 0.5) * cellSizeY) - y) / cellSizeY;
        if (fx < -0.5 || fy < -0.5 || fx > ncols - 0.5 || fy > nrows - 0.5) {
            return Double.NaN;
        }
        int c0 = Math.max(0, Math.min(ncols - 1, (int) Math.floor(fx)));
        int r0 = Math.max(0, Math.min(nrows - 1, (int) Math.floor(fy)));
        int c1 = Math.min(ncols - 1, c0 + 1);
        int r1 = Math.min(nrows - 1, r0 + 1);
        double tx = Math.max(0, Math.min(1, fx - c0));
        double ty = Math.max(0, Math.min(1, fy - r0));

        double v00 = isValid(r0, c0) ? values[r0][c0] : Double.NaN;
        double v10 = isValid(r0, c1) ? values[r0][c1] : Double.NaN;
        double v01 = isValid(r1, c0) ? values[r1][c0] : Double.NaN;
        double v11 = isValid(r1, c1) ? values[r1][c1] : Double.NaN;
        if (Double.isFinite(v00) && Double.isFinite(v10) && Double.isFinite(v01) && Double.isFinite(v11)) {
            double top = v00 * (1 - tx) + v10 * tx;
            double bot = v01 * (1 - tx) + v11 * tx;
            return top * (1 - ty) + bot * ty;
        }
        int rn = Math.max(0, Math.min(nrows - 1, (int) Math.round(fy)));
        int cn = Math.max(0, Math.min(ncols - 1, (int) Math.round(fx)));
        return isValid(rn, cn) ? values[rn][cn] : Double.NaN;
    }

    public Map<String, Object> toGridPayload() {
        List<List<Double>> rows = new ArrayList<>(nrows);
        for (int r = 0; r < nrows; r++) {
            List<Double> row = new ArrayList<>(ncols);
            for (int c = 0; c < ncols; c++) {
                row.add(Double.isFinite(values[r][c]) ? values[r][c] : noData);
            }
            rows.add(row);
        }
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("ncols", ncols);
        map.put("nrows", nrows);
        map.put("xllCorner", xllCorner);
        map.put("yllCorner", yllCorner);
        map.put("cellSizeX", cellSizeX);
        map.put("cellSizeY", cellSizeY);
        map.put("srid", srid);
        map.put("noData", noData);
        map.put("values", rows);
        return map;
    }

    @SuppressWarnings("unchecked")
    public static DemGrid fromGridPayload(Map<String, Object> payload) {
        if (payload == null || payload.isEmpty()) {
            throw new IllegalArgumentException("terrain dataset has no grid payload");
        }
        int ncols = reqInt(payload, "ncols");
        int nrows = reqInt(payload, "nrows");
        validateDims(ncols, nrows);
        double xll = reqDouble(payload, "xllCorner");
        double yll = reqDouble(payload, "yllCorner");
        double cx = reqDouble(payload, "cellSizeX");
        double cy = reqDouble(payload, "cellSizeY");
        int srid = payload.get("srid") instanceof Number n ? n.intValue() : 4326;
        double noData = payload.get("noData") instanceof Number n ? n.doubleValue() : DEFAULT_NODATA;
        Object rawRows = payload.get("values");
        if (!(rawRows instanceof List<?> rowList) || rowList.size() != nrows) {
            throw new IllegalArgumentException("invalid DEM grid payload rows");
        }
        double[][] vals = new double[nrows][ncols];
        for (int r = 0; r < nrows; r++) {
            List<?> row = (List<?>) rowList.get(r);
            if (row == null || row.size() != ncols) {
                throw new IllegalArgumentException("invalid DEM grid row length at row " + r);
            }
            for (int c = 0; c < ncols; c++) {
                Object cell = row.get(c);
                vals[r][c] = cell instanceof Number n ? n.doubleValue() : noData;
            }
        }
        return new DemGrid(ncols, nrows, xll, yll, cx, cy, srid, noData, vals);
    }

    /** Parses standard Esri ASCII Grid (.asc). */
    public static DemGrid parseAsciiGrid(byte[] content, int srid) {
        if (content == null || content.length == 0) {
            throw new IllegalArgumentException("ASCII grid file is empty");
        }
        String text = new String(content, StandardCharsets.UTF_8);
        if (text.startsWith("\uFEFF")) text = text.substring(1);
        String[] lines = text.split("\\r?\\n");

        Integer ncols = null, nrows = null;
        Double xll = null, yll = null, cellX = null, cellY = null;
        boolean xIsCenter = false, yIsCenter = false;
        double noData = DEFAULT_NODATA;
        int dataStart = -1;

        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.isEmpty()) continue;
            String[] tokens = line.split("\\s+");
            String key = tokens[0].toLowerCase(Locale.ROOT);
            if (tokens.length == 2 && isHeaderKey(key)) {
                switch (key) {
                    case "ncols" -> ncols = Integer.parseInt(tokens[1]);
                    case "nrows" -> nrows = Integer.parseInt(tokens[1]);
                    case "xllcorner" -> { xll = Double.parseDouble(tokens[1]); xIsCenter = false; }
                    case "xllcenter" -> { xll = Double.parseDouble(tokens[1]); xIsCenter = true; }
                    case "yllcorner" -> { yll = Double.parseDouble(tokens[1]); yIsCenter = false; }
                    case "yllcenter" -> { yll = Double.parseDouble(tokens[1]); yIsCenter = true; }
                    case "cellsize" -> { double cs = Double.parseDouble(tokens[1]); cellX = cs; cellY = cs; }
                    case "dx" -> cellX = Double.parseDouble(tokens[1]);
                    case "dy" -> cellY = Double.parseDouble(tokens[1]);
                    case "nodata_value" -> noData = Double.parseDouble(tokens[1]);
                }
            } else {
                dataStart = i;
                break;
            }
        }
        if (ncols == null || nrows == null || xll == null || yll == null || cellX == null || cellY == null || dataStart < 0) {
            throw new IllegalArgumentException("invalid Esri ASCII grid header");
        }
        if (cellX <= 0 || cellY <= 0) {
            throw new IllegalArgumentException("ASCII grid cellsize must be positive");
        }
        validateDims(ncols, nrows);
        if (xIsCenter) xll -= 0.5 * cellX;
        if (yIsCenter) yll -= 0.5 * cellY;

        List<Double> nums = new ArrayList<>(ncols * nrows);
        for (int i = dataStart; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.isEmpty()) continue;
            for (String tok : line.split("\\s+")) {
                nums.add(Double.parseDouble(tok));
            }
        }
        if (nums.size() != ncols * nrows) {
            throw new IllegalArgumentException("ASCII grid expected " + (ncols * nrows) + " values, found " + nums.size());
        }
        double[][] vals = new double[nrows][ncols];
        for (int r = 0; r < nrows; r++) {
            for (int c = 0; c < ncols; c++) {
                vals[r][c] = nums.get(r * ncols + c);
            }
        }
        return new DemGrid(ncols, nrows, xll, yll, cellX, cellY, srid, noData, vals);
    }

    /** Parses regular lon,lat,elevation_m CSV grid. */
    public static DemGrid parseCsvGrid(byte[] content, int srid) {
        if (content == null || content.length == 0) {
            throw new IllegalArgumentException("CSV grid file is empty");
        }
        String text = new String(content, StandardCharsets.UTF_8);
        if (text.startsWith("\uFEFF")) text = text.substring(1);
        String[] lines = text.split("\\r?\\n");
        if (lines.length < 2) {
            throw new IllegalArgumentException("CSV grid requires header and elevation rows");
        }
        String[] headers = lines[0].trim().split(",");
        int lonIdx = findIdx(headers, "lon", "lng", "longitude", "x");
        int latIdx = findIdx(headers, "lat", "latitude", "y");
        int elevIdx = findIdx(headers, "elevation_m", "elevation", "elev", "z");
        if (lonIdx < 0 || latIdx < 0 || elevIdx < 0) {
            throw new IllegalArgumentException("CSV grid must contain lon, lat, and elevation_m columns");
        }

        TreeSet<Double> xs = new TreeSet<>();
        TreeSet<Double> ys = new TreeSet<>();
        List<double[]> pts = new ArrayList<>();
        for (int i = 1; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.isEmpty()) continue;
            String[] cols = line.split(",");
            double x = Double.parseDouble(cols[lonIdx].trim());
            double y = Double.parseDouble(cols[latIdx].trim());
            double z = Double.parseDouble(cols[elevIdx].trim());
            xs.add(x);
            ys.add(y);
            pts.add(new double[]{x, y, z});
            if (pts.size() > MAX_CELLS) {
                throw new IllegalArgumentException("CSV grid exceeds maximum cell count of " + MAX_CELLS);
            }
        }
        if (xs.size() < 2 || ys.size() < 2) {
            throw new IllegalArgumentException("CSV grid requires at least a 2x2 elevation grid");
        }
        List<Double> xList = new ArrayList<>(xs);
        List<Double> yList = new ArrayList<>(ys);
        double dx = (xList.get(xList.size() - 1) - xList.get(0)) / (xList.size() - 1);
        double dy = (yList.get(yList.size() - 1) - yList.get(0)) / (yList.size() - 1);
        int ncols = xList.size();
        int nrows = yList.size();
        validateDims(ncols, nrows);

        Map<Double, Integer> xIdx = new HashMap<>();
        for (int c = 0; c < ncols; c++) xIdx.put(xList.get(c), c);
        Map<Double, Integer> yIdx = new HashMap<>();
        for (int r = 0; r < nrows; r++) yIdx.put(yList.get(nrows - 1 - r), r);

        double[][] vals = new double[nrows][ncols];
        for (double[] row : vals) Arrays.fill(row, DEFAULT_NODATA);
        for (double[] p : pts) {
            Integer c = xIdx.get(p[0]);
            Integer r = yIdx.get(p[1]);
            if (c != null && r != null) vals[r][c] = p[2];
        }
        return new DemGrid(ncols, nrows, xList.get(0) - 0.5 * dx, yList.get(0) - 0.5 * dy, dx, dy, srid, DEFAULT_NODATA, vals);
    }

    private static boolean isHeaderKey(String k) {
        return switch (k) {
            case "ncols", "nrows", "xllcorner", "xllcenter", "yllcorner", "yllcenter",
                 "cellsize", "dx", "dy", "nodata_value" -> true;
            default -> false;
        };
    }

    private static int findIdx(String[] headers, String... names) {
        for (int i = 0; i < headers.length; i++) {
            String h = headers[i].trim().toLowerCase(Locale.ROOT);
            for (String n : names) if (h.equals(n)) return i;
        }
        return -1;
    }

    private static void validateDims(int ncols, int nrows) {
        if (ncols < 2 || nrows < 2) {
            throw new IllegalArgumentException("DEM grid must be at least 2x2 cells");
        }
        if ((long) ncols * nrows > MAX_CELLS) {
            throw new IllegalArgumentException("DEM grid exceeds maximum cell count of " + MAX_CELLS);
        }
    }

    private static int reqInt(Map<String, Object> m, String k) {
        Object v = m.get(k);
        if (!(v instanceof Number n)) throw new IllegalArgumentException("missing integer field: " + k);
        return n.intValue();
    }

    private static double reqDouble(Map<String, Object> m, String k) {
        Object v = m.get(k);
        if (!(v instanceof Number n)) throw new IllegalArgumentException("missing numeric field: " + k);
        return n.doubleValue();
    }
}
