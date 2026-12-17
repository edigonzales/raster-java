package ch.so.agi.raster;

import java.util.Objects;

/**
 * North-up grid with outer pixel edges, positive X step and negative Y step.
 * Each axis needs enough precision to separate all centres from both adjacent edges.
 * A multi-cell axis requires at least two ULPs at the coarsest endpoint.
 */
public record RasterGrid(int width, int height, RasterMetadata.GeoReference reference, GeoKeys geoKeys) {
    record AxisWeights(int index, double lower, double upper) {}

    public record Window(int column, int row, int width, int height) {
        static final int MAX_SAMPLES = Integer.MAX_VALUE - 8;

        public Window {
            if (column < 0 || row < 0 || width <= 0 || height <= 0
                    || (long) column + width > Integer.MAX_VALUE || (long) row + height > Integer.MAX_VALUE) {
                throw new IllegalArgumentException("Window must be nonempty with representable pixel bounds");
            }
        }

        public int right() { return column + width; }
        public int bottom() { return row + height; }

        int sampleCount(int bands) {
            long pixels = (long) width * height;
            if (pixels > MAX_SAMPLES / bands) {
                throw new IllegalArgumentException("Window contains too many samples for a Java array");
            }
            return (int) pixels * bands;
        }

        void checkInside(int rasterWidth, int rasterHeight) {
            if (right() > rasterWidth || bottom() > rasterHeight) {
                throw new IllegalArgumentException("Window must be inside the raster");
            }
        }
    }

    public record Bounds(double west, double south, double east, double north) {
        public Bounds {
            if (!Double.isFinite(west) || !Double.isFinite(south) || !Double.isFinite(east) || !Double.isFinite(north)
                    || !(west < east && south < north)) {
                throw new IllegalArgumentException("Invalid raster bounds");
            }
        }
    }

    public RasterGrid {
        Objects.requireNonNull(reference);
        Objects.requireNonNull(geoKeys);
        if (width <= 0 || height <= 0 || !Double.isFinite(reference.stepX()) || !Double.isFinite(reference.stepY())
                || !Double.isFinite(reference.west()) || !Double.isFinite(reference.north())
                || !Double.isFinite(reference.east()) || !Double.isFinite(reference.south())
                || !(reference.stepX() > 0 && reference.stepY() < 0
                && reference.west() < reference.east() && reference.south() < reference.north())) {
            throw new IllegalArgumentException("Invalid north-up grid");
        }
        if (!RasterMath.sameEdge(reference.east(), Math.fma(width, reference.stepX(), reference.west()),
                reference.stepX(), width)
                || !RasterMath.sameEdge(reference.south(), Math.fma(height, reference.stepY(), reference.north()),
                        reference.stepY(), height)) {
            throw new IllegalArgumentException("Grid dimensions and outer edges disagree");
        }
        if (!distinguishable(reference.west(), reference.east(), reference.stepX(), width)
                || !distinguishable(-reference.north(), -reference.south(), -reference.stepY(), height)) {
            throw new IllegalArgumentException("Grid pixel centres are not representable at this coordinate precision");
        }
    }

    public static RasterGrid of(int width, int height, double west, double north, double stepX, double stepY,
            GeoKeys geoKeys) {
        return new RasterGrid(width, height, new RasterMetadata.GeoReference(west, north,
                Math.fma(width, stepX, west), Math.fma(height, stepY, north), stepX, stepY), geoKeys);
    }

    public static RasterGrid from(RasterMetadata metadata) {
        return new RasterGrid(metadata.width(), metadata.height(), metadata.geoReference()
                .orElseThrow(() -> new IllegalArgumentException("Raster requires georeferencing")), metadata.geoKeys());
    }

    public double edgeX(int column) {
        return column == width ? reference.east() : Math.fma(column, reference.stepX(), reference.west());
    }

    public double edgeY(int row) {
        return row == height ? reference.south() : Math.fma(row, reference.stepY(), reference.north());
    }

    public double centerX(int column) {
        return reference.centerX(column);
    }

    public double centerY(int row) {
        return reference.centerY(row);
    }

    /** Returns -1 outside the half-open X extent, including nonfinite coordinates. */
    public int column(double x) {
        if (!(x >= reference.west() && x < reference.east())) return -1;
        return cell(x, reference.west(), reference.east(), reference.stepX(), width);
    }

    /** Returns -1 outside the half-open Y extent, including nonfinite coordinates. */
    public int row(double y) {
        if (!(y <= reference.north() && y > reference.south())) return -1;
        return cell(-y, -reference.north(), -reference.south(), -reference.stepY(), height);
    }

    /** Expands to the touched pixels after intersecting bounds with this grid. */
    public Window snapAndClip(Bounds bounds) {
        double west = Math.max(bounds.west, reference.west());
        double east = Math.min(bounds.east, reference.east());
        double north = Math.min(bounds.north, reference.north());
        double south = Math.max(bounds.south, reference.south());
        if (!(west < east && south < north)) throw new IllegalArgumentException("Bounds do not overlap the raster");
        int left = column(west);
        int top = row(north);
        int right = width;
        if (east < reference.east()) {
            right = column(east);
            if (east > edgeX(right)) right++;
        }
        int bottom = height;
        if (south > reference.south()) {
            bottom = row(south);
            if (south < edgeY(bottom)) bottom++;
        }
        return new Window(left, top, right - left, bottom - top);
    }

    double columnPosition(double x) {
        return position(x, reference.west(), reference.stepX());
    }

    double rowPosition(double y) {
        return position(y, reference.north(), reference.stepY());
    }

    AxisWeights columnWeights(double x) {
        return weights(x, reference.west(), reference.stepX(), width, column(x));
    }

    AxisWeights rowWeights(double y) {
        return weights(-y, -reference.north(), -reference.stepY(), height, row(y));
    }

    private static boolean distinguishable(double start, double end, double step, int size) {
        if (!(Math.fma(0.5, step, start) > start && Math.fma(size - 0.5, step, start) < end)) return false;
        if (size == 1) return true;
        // A half-step must separate every edge from its centre after rounding.
        double spacing = Math.max(Math.ulp(start), Math.ulp(end));
        return step > 2 * spacing || (step == 2 * spacing && start % spacing == 0);
    }

    private static AxisWeights weights(double coordinate, double origin, double step, int size, int cell) {
        double center = Math.fma(cell + 0.5, step, origin);
        int left = coordinate < center ? cell - 1 : cell;
        if (coordinate == center || left < 0 || left == size - 1) return new AxisWeights(cell, 1, 0);
        double west = Math.fma(left + 0.5, step, origin);
        double east = Math.fma(left + 1.5, step, origin);
        if (!Double.isFinite(east - west)) {
            west /= 2;
            east /= 2;
            coordinate /= 2;
        }
        // The shared axis divisor cancels when the two-dimensional mean is normalized.
        return new AxisWeights(left, east - coordinate, coordinate - west);
    }

    private static double position(double coordinate, double edge, double step) {
        double delta = coordinate - edge;
        return Double.isFinite(delta) ? delta / step : coordinate / step - edge / step;
    }

    private static int cell(double value, double origin, double end, double step, int size) {
        int candidate = Math.clamp((int) position(value, origin, step), 0, size - 1);
        double left = Math.fma(candidate, step, origin);
        double right = candidate == size - 1 ? end : Math.fma(candidate + 1, step, origin);
        if (value >= left && value < right) return candidate;
        // At large origins, inversion can round to the other side of a represented edge.
        int lo = 0, hi = size;
        while (lo + 1 < hi) {
            int mid = lo + (hi - lo) / 2;
            if (value < Math.fma(mid, step, origin)) hi = mid;
            else lo = mid;
        }
        return lo;
    }
}
