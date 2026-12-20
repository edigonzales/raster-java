package ch.so.agi.raster;

import static ch.so.agi.crs.CrsCatalog.Compatibility.DIFFERENT;
import static ch.so.agi.crs.CrsCatalog.Compatibility.MATCH;

import ch.so.agi.raster.RasterGrid.AxisWeights;
import ch.so.agi.raster.RasterGrid.Bounds;
import ch.so.agi.raster.RasterGrid.Window;
import ch.so.agi.crs.CrsCatalog;
import ch.so.agi.crs.GeoKeys;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.IntToDoubleFunction;

/** Window-based operations on north-up rasters. Coordinates are in the raster CRS. */
public final class RasterOperations {
    /** Methods operating on raw samples, without scale or offset. */
    public enum Resampling {
        /** Take the source pixel containing the target centre. */
        NEAREST,
        /** Interpolate valid neighbours at pixel centres, renormalising positive weights. */
        BILINEAR,
        /** Take the largest valid sample on nested grids with integral step ratios. */
        MAX
    }

    static final int READ_SIDE = 256;
    static final int DEFAULT_WORKERS = 4;

    private RasterOperations() {}

    /** A read-only result backed by the caller's open source readers. */
    public static final class Result extends RasterSource {
        private final RasterMetadata metadata;
        private final List<RasterSource> readers;
        private final RasterWriter.Tiles tiles;
        private final boolean masked;

        private Result(RasterMetadata metadata, RasterSource source, RasterWriter.Tiles tiles) {
            this(metadata, source.readers(), tiles, source.hasMask());
        }

        private Result(RasterMetadata metadata, List<RasterSource> readers, RasterWriter.Tiles tiles, boolean masked) {
            this.masked = masked;
            this.metadata = metadata;
            this.readers = readers;
            this.tiles = tiles;
        }

        @Override
        List<RasterSource> readers() {
            return readers;
        }

        @Override public boolean hasMask() { return masked; }

        @Override List<LocalTiffSource.Identity> inputs() {
            return readers.stream().flatMap(s -> s.inputs().stream()).distinct().toList();
        }

        @Override void checkOpen() throws IOException {
            for (var reader : readers) reader.checkOpen();
        }

        @Override public void close() { /* The caller owns the sources. */ }

        @Override
        public RasterMetadata metadata() {
            return metadata;
        }

        @Override
        public RasterSamples readBands(int column, int row, int width, int height) throws IOException {
            new Window(column, row, width, height).checkInside(metadata.width(), metadata.height());
            checkOpen();
            return tiles.read(column, row, width, height);
        }

        /**
         * Streams this view with source protection via {@link RasterWriter#write(java.nio.file.Path, RasterSource, RasterWriter.Options)}.
         * @param target output file in an existing directory
         * @param options output encoding and replacement policy
         * @throws IllegalArgumentException for unsupported output settings or raster layout
         * @throws IOException for source, encoding or atomic publication failures
         */
        public void write(Path target, RasterWriter.Options options) throws IOException {
            RasterWriter.write(target, this, options);
        }
    }

    /**
     * Intersects the existing explicit mask with a coincident single-band UInt8 mask.
     * Keep both sources open and stable. A zero or invalid mask sample excludes a pixel.
     * @param source original values
     * @param mask single-band source, nonzero values mark valid pixels
     * @return lazy view with an explicit per-pixel mask
     * @throws IOException for CRS lookup failures
     */
    public static Result withMask(RasterSource source, RasterSource mask) throws IOException {
        var a = source.metadata();
        var b = mask.metadata();
        if (b.bandCount() != 1 || b.sampleType() != SampleType.UInt8 || a.width() != b.width()
                || a.height() != b.height() || a.rasterType() != b.rasterType()
                || !samePixels(a.geoReference(), b.geoReference())) {
            throw new IllegalArgumentException("Mask requires a coincident single UInt8 band");
        }
        if (a.geoReference().isPresent() || !a.geoKeys().entries().isEmpty() || !b.geoKeys().entries().isEmpty()) {
            requireCompatible(CrsCatalog.load().compare(a.geoKeys(), b.geoKeys()));
        }
        var readers = java.util.stream.Stream.concat(source.readers().stream(), mask.readers().stream()).distinct().toList();
        return new Result(a, readers, (x, y, w, h) -> {
            var data = source.readBands(x, y, w, h);
            var validity = mask.readBands(x, y, w, h);
            byte[] bits = new byte[w * h];
            for (int i = 0; i < bits.length; i++) {
                if (data.validPixel(i) && validity.validPixel(i) && validity.bytes()[i] != 0
                        && b.isValidSample(validity.value(i))) bits[i] = -1;
            }
            data.mask = bits;
            return data;
        }, true);
    }

    /**
     * Evaluates a pixel formula such as {@code max(0, DOM - DTM)} on coincident grids.
     * Names select raw band zero by default, {@code A[2]} selects the third band.
     * Arithmetic propagates invalid samples and nonfinite results as NaN. Use
     * {@code if(isNoData(A), B, A)} to substitute values. The first referenced
     * input supplies horizontal georeferencing. No units or height datum are inferred.
     * Keep all readers open and stable. Concurrent reads allocate independent input
     * windows and output arrays. The functions focalMin, focalMax, focalRange, focalCount,
     * focalSum, focalMean, focalMedian, focalStdDev (population), erode, dilate and
     * fillNoData take an expression and an integer pixel radius. Gaussian smoothing
     * uses {@code gaussian(A,r,sigma)} with positive sigma in pixels. Neighbourhoods
     * use independent scratch arrays per worker. See {@link #calc(String, Map, Map)}
     * for edges, missing values, kernels and the cumulative radius limit.
     * @param expression case-sensitive formula, up to 128 operands and operators combined
     * @param inputs named readers or views, all referenced in the expression
     * @return lazy single-band Float64 view with NaN NoData
     * @throws IllegalArgumentException for invalid expressions, grids, bands or CRS
     * @throws IOException if loading CRS definitions or constructing GeoKeys fails
     */
    public static Result calc(String expression, Map<String, ? extends RasterSource> inputs) throws IOException {
        return calc(expression, inputs, Map.of());
    }

    /**
     * Evaluates a formula with named kernels for {@code convolve(A,K)}. Each kernel
     * is copied, has odd dimensions and finite coefficients, and is flipped on both axes.
     * Neighbourhoods ignore invalid neighbours and stop at grid edges. Only
     * {@code fillNoData(A,r)} replaces invalid centres, once, using inverse squared
     * pixel distance within a circle. The combined radius along any expression
     * path is at most 256. Concurrent calls own their expanded windows. Keep
     * all sources open and unchanged, as for {@link #calc(String, Map)}.
     * @param expression raster formula
     * @param inputs raster names and open sources
     * @param kernels named row-major kernels, all referenced
     * @return lazy single-band Float64 view with NaN NoData
     * @throws IllegalArgumentException for invalid formulas, kernels, grids, bands or CRS
     * @throws IOException for CRS resolution errors
     */
    public static Result calc(String expression, Map<String, ? extends RasterSource> inputs,
            Map<String, double[][]> kernels) throws IOException {
        var formula = new RasterFormula(expression, inputs, kernels);
        var sources = formula.sources();
        var first = sources.getFirst().metadata();
        var catalog = CrsCatalog.load();
        var horizontal = catalog.identify(first.geoKeys());
        var vertical = horizontal.verticalDeclared() ? horizontal : null;
        for (int i = 1; i < sources.size(); i++) {
            var data = sources.get(i).metadata();
            if (first.width() != data.width() || first.height() != data.height()
                    || first.rasterType() != data.rasterType()
                    || !samePixels(first.geoReference(), data.geoReference())) {
                throw new IllegalArgumentException("Different pixel grids. Use align or clip before calc");
            }
            if (first.geoReference().isPresent()
                    || !first.geoKeys().entries().isEmpty() || !data.geoKeys().entries().isEmpty()) {
                var current = catalog.identify(data.geoKeys());
                requireCompatible(horizontal.compare(current));
                if (current.verticalDeclared()) {
                    if (vertical != null) requireCompatible(vertical.compare(current));
                    vertical = current;
                }
            }
        }
        var reference = first.geoReference().map(g -> new RasterMetadata.GeoReference(
                g.west(), g.north(), g.east(), g.south(), g.stepX(), g.stepY()));
        var output = new RasterMetadata(first.width(), first.height(), SampleType.Float64, 1,
                RasterMetadata.Alpha.NONE, horizontalKeys(first.geoKeys()), first.rasterType(), reference,
                OptionalDouble.of(Double.NaN), List.of(RasterMetadata.BandMetadata.EMPTY));
        var readers = sources.stream().flatMap(s -> s.readers().stream()).distinct().toList();
        return new Result(output, readers, formula, false);
    }

    private static boolean samePixels(Optional<RasterMetadata.GeoReference> a, Optional<RasterMetadata.GeoReference> b) {
        if (a.isEmpty() || b.isEmpty()) return a.isEmpty() && b.isEmpty();
        var x = a.get();
        var y = b.get();
        return x.west() == y.west() && x.north() == y.north()
                && x.stepX() == y.stepX() && x.stepY() == y.stepY();
    }

    private static GeoKeys horizontalKeys(GeoKeys keys) throws IOException {
        short[] directory = keys.sortedDirectoryValues();
        if (directory.length == 0) return keys;
        int end = 4 + 4 * Short.toUnsignedInt(directory[3]);
        int target = 4;
        for (int pos = 4; pos < end; pos += 4) {
            int id = Short.toUnsignedInt(directory[pos]);
            if (id >= 4096 && id <= 4099) continue;
            System.arraycopy(directory, pos, directory, target, 4);
            target += 4;
        }
        if (target == end) return keys;
        // Relocate out-of-line SHORT parameters after removing the vertical entries.
        directory[3] = (short) (target / 4 - 1);
        for (int pos = 4; pos < target; pos += 4) {
            if (Short.toUnsignedInt(directory[pos + 1]) == GeoKeys.DIRECTORY) directory[pos + 3] -= end - target;
        }
        System.arraycopy(directory, end, directory, target, directory.length - end);
        return GeoKeys.of(Arrays.copyOf(directory, directory.length - end + target),
                keys.parameterValues(), keys.asciiValues());
    }

    /**
     * Samples one band at a point in the source CRS.
     * @param source open reader with a north-up grid
     * @param band zero-based band index
     * @param x model X
     * @param y model Y
     * @return raw value of the containing cell, empty outside or for nonfinite or NoData samples
     * @throws IllegalArgumentException for an invalid grid or band
     * @throws IOException if reading the sample fails
     */
    public static OptionalDouble sample(RasterSource source, int band, double x, double y) throws IOException {
        var metadata = source.metadata();
        if (band < 0 || band >= metadata.bandCount()) {
            throw new IllegalArgumentException("Band index outside the raster: " + band);
        }
        var grid = RasterGrid.from(metadata);
        int col = grid.column(x), row = grid.row(y);
        if (col < 0 || row < 0) return OptionalDouble.empty();
        var samples = source.readBand(band, col, row, 1, 1);
        if (!samples.validPixel(0)) return OptionalDouble.empty();
        double value = samples.value(0);
        return metadata.isValidSample(value) ? OptionalDouble.of(value) : OptionalDouble.empty();
    }

    /**
     * Checks the horizontal CRS and any mutually declared vertical CRS before
     * sampling. A missing vertical CRS on either side is allowed.
     * @param source open reader with a north-up grid
     * @param band zero-based band index
     * @param x model X
     * @param y model Y
     * @param catalog CRS definitions used for comparison
     * @param coordinateWkt WKT of the query coordinates, for example from LAS
     * @return raw value of the containing cell, empty outside or for nonfinite or NoData samples
     * @throws IllegalArgumentException for incompatible or unresolved required CRS, invalid grid or band
     * @throws IOException if reading the sample fails
     */
    public static OptionalDouble sample(RasterSource source, int band, double x, double y,
            CrsCatalog catalog, String coordinateWkt) throws IOException {
        requireCompatible(catalog.compare(source.metadata().geoKeys(), coordinateWkt));
        return sample(source, band, x, y);
    }

    /**
     * Includes all pixels with positive overlap in the source CRS.
     * @param source open reader or lazy result
     * @param bounds model bounds to intersect with the raster
     * @return a lazy view preserving raw samples and band metadata
     * @throws IllegalArgumentException for missing or invalid georeferencing or empty overlap
     */
    public static Result clip(RasterSource source, Bounds bounds) {
        return clip(source, RasterGrid.from(source.metadata()).snapAndClip(bounds));
    }

    /**
     * Selects a pixel rectangle even without georeferencing.
     * @param source open reader or lazy result
     * @param window nonempty in-bounds window
     * @return a lazy view preserving raw samples and band metadata
     * @throws IllegalArgumentException for out-of-bounds pixels or unrepresentable outer edges
     */
    public static Result clip(RasterSource source, Window window) {
        var input = source.metadata();
        window.checkInside(input.width(), input.height());
        var reference = input.geoReference().map(geo -> {
            double west = Math.fma(window.column(), geo.stepX(), geo.west());
            double north = Math.fma(window.row(), geo.stepY(), geo.north());
            double east = Math.fma(window.width(), geo.stepX(), west);
            double south = Math.fma(window.height(), geo.stepY(), north);
            if (!(west < east && north > south && Double.isFinite(east) && Double.isFinite(south))) {
                throw new IllegalArgumentException("Clipped outer edges are not representable");
            }
            return new RasterMetadata.GeoReference(west, north, east, south,
                    geo.stepX(), geo.stepY(), geo.scaleZ(), geo.offsetZ());
        });
        var output = input.withGrid(window.width(), window.height(), reference, input.sampleType(), input.noData());
        return new Result(output, source,
                (x, y, w, h) -> source.readBands(window.column() + x, window.row() + y, w, h));
    }

    /**
     * Aligns using the source sentinel or, if absent, NaN for floating point.
     * Nearest retains the raw bits of invalid source samples. Integer gaps
     * require a sentinel when read unless a mask excludes the whole pixel.
     * @param source open reader or lazy result
     * @param target north-up grid with matching horizontal CRS and compatible heights
     * @param method resampling method, nearest only for RGB and RGBA
     * @param catalog CRS definitions used for comparison
     * @return a lazy view using Float64 for bilinear and the source type otherwise
     * @throws IllegalArgumentException for incompatible grids, CRS, method or lossy sentinel
     * @throws IOException if the sentinel cannot be parsed in the output type
     */
    public static Result align(RasterSource source, RasterGrid target, Resampling method, CrsCatalog catalog)
            throws IOException {
        return align(source, target, method, catalog, OptionalDouble.empty());
    }

    /**
     * Aligns without reprojection. Source keys and band properties are preserved.
     * Both declared vertical systems must match. An explicit sentinel replaces
     * invalid unmasked nearest samples too. Missing integer sentinels for unmasked gaps and collisions of
     * valid results with NoData fail with IOException during reads.
     * @param source open reader or lazy result
     * @param target north-up grid with matching horizontal CRS and compatible heights
     * @param method resampling method, nearest only for RGB and RGBA
     * @param catalog CRS definitions used for comparison
     * @param outputNoData exact output sentinel, empty to use the default policy
     * @return a lazy view using Float64 for bilinear and the source type otherwise
     * @throws IllegalArgumentException for incompatible grids, CRS, method or lossy sentinel
     * @throws IOException if the sentinel cannot be parsed in the output type
     */
    public static Result align(RasterSource source, RasterGrid target, Resampling method, CrsCatalog catalog,
            OptionalDouble outputNoData) throws IOException {
        Objects.requireNonNull(method);
        var input = source.metadata();
        var grid = RasterGrid.from(input);
        requireCompatible(catalog.compare(grid.geoKeys(), target.geoKeys()));
        if (method != Resampling.NEAREST && input.photometricInterpretation() == 2) {
            throw new IllegalArgumentException("RGB and RGBA support nearest-neighbor alignment");
        }
        var type = method == Resampling.BILINEAR ? SampleType.Float64 : input.sampleType();
        var sentinel = sentinel(input, type, outputNoData);
        var ref = target.reference();
        var geo = new RasterMetadata.GeoReference(ref.west(), ref.north(), ref.east(), ref.south(),
                ref.stepX(), ref.stepY(), grid.reference().scaleZ(), grid.reference().offsetZ());
        var output = input.withGrid(target.width(), target.height(), Optional.of(geo), type, sentinel);
        if (method == Resampling.MAX) {
            var mapping = MaxMapping.between(grid, target);
            return new Result(output, source,
                    (x, y, w, h) -> maximum(source, output, mapping, new Window(x, y, w, h)));
        }
        var resampler = new Interpolation(source, grid, target, output, method == Resampling.BILINEAR,
                outputNoData.isPresent());
        return new Result(output, source, (x, y, w, h) -> resampler.read(new Window(x, y, w, h)));
    }

    /**
     * Writes a mosaic with default NoData and up to four available processors.
     * See {@link #mosaic(List, Path, RasterWriter.Options, OptionalDouble, int)}.
     * @param inputs local files in increasing priority order
     * @param target destination file
     * @param options output encoding and replacement policy
     * @throws IllegalArgumentException for incompatible inputs or output settings
     * @throws IOException for read, encoding or publication failures
     */
    public static void mosaic(List<Path> inputs, Path target, RasterWriter.Options options) throws IOException {
        mosaic(inputs, target, options, OptionalDouble.empty(), DEFAULT_WORKERS);
    }

    /**
     * Writes the rectangular union of aligned local rasters. Requires matching GeoKeys,
     * CRS, pixel steps, Z transform, types and band metadata. The last finite, non-NoData
     * sample wins per numeric band. RGB(A) pixels replace whole pixels including alpha
     * and require unchanged NoData. Uncovered samples require an output sentinel unless the entire pixel is masked.
     * Keep files stable until return. Independent calls may write different targets
     * concurrently. Memory covers input descriptors plus tile, decode and compression
     * buffers per worker, plus up to 17 shared 64 KiB decode buffers. The operation
     * keeps at most one open input per worker and closes all readers before publication.
     * @param inputs nonempty list of local files in increasing priority order
     * @param target output file in an existing directory, distinct from every input
     * @param options output encoding and replacement policy
     * @param outputNoData exact sentinel, empty for the first file's value or NaN for floats without one
     * @param workers positive maximum parallelism, capped at available processors
     * @throws IllegalArgumentException for incompatible inputs, parallelism or output settings
     * @throws IOException for I/O failures, missing or invalid sentinels, collisions or publication failures
     */
    public static void mosaic(List<Path> inputs, Path target, RasterWriter.Options options,
            OptionalDouble outputNoData, int workers) throws IOException {
        if (workers < 1) throw new IllegalArgumentException("Mosaic requires a positive worker count");
        var mosaic = RasterMosaic.open(inputs, outputNoData);
        RasterWriter.write(target, mosaic.metadata(), options, mosaic::read, mosaic.inputs(),
                Math.min(workers, Runtime.getRuntime().availableProcessors()), mosaic, mosaic.hasMask());
    }

    static OptionalDouble sentinel(RasterMetadata input, SampleType type, OptionalDouble outputNoData)
            throws IOException {
        OptionalDouble sentinel = outputNoData.isPresent() ? outputNoData : input.noData();
        if (sentinel.isEmpty() && type.floatingPoint()) sentinel = OptionalDouble.of(Double.NaN);
        if (sentinel.isPresent()
                && !sentinel.equals(OptionalDouble.of(type.parseNoData(Double.toString(sentinel.getAsDouble()))))) {
            throw new IllegalArgumentException("NoData is not representable in " + type);
        }
        return sentinel;
    }

    static long offset(double coordinate, double origin, double step) {
        double rounded = Math.rint(RasterGrid.position(coordinate, origin, step));
        double expected = Math.fma(rounded, step, origin);
        double tolerance = 4 * Math.max(Math.max(Math.ulp(coordinate), Math.ulp(origin)),
                Math.abs(rounded) * Math.ulp(step));
        if (!(Math.abs(rounded) <= 0x1p53 && Double.isFinite(expected)
                && Math.abs(coordinate - expected) <= Math.min(tolerance, Math.abs(step) * 1e-6))) {
            throw new IllegalArgumentException("Incompatible grid origins");
        }
        return (long) rounded;
    }

    static void requireCompatible(CrsCatalog.Comparison comparison) {
        if (comparison.horizontal() != MATCH) {
            throw new IllegalArgumentException("Horizontal CRS compatibility is required");
        }
        if (comparison.vertical() == DIFFERENT) {
            throw new IllegalArgumentException("Vertical CRS differs");
        }
        if (comparison.bothVerticalDeclared() && comparison.vertical() != MATCH) {
            throw new IllegalArgumentException("Cannot establish vertical CRS compatibility");
        }
    }

    static RasterSamples samples(RasterMetadata metadata, Window window) {
        return new RasterSamples(metadata.sampleType(), window.sampleCount(metadata.bandCount()));
    }

    static void missing(RasterSamples samples, RasterMetadata metadata, int index) throws IOException {
        if (metadata.noData().isEmpty()) {
            throw new IOException("Invalid output pixel needs an explicit NoData value");
        }
        samples.putValue(index, metadata.noData().getAsDouble());
    }

    static void checkCollision(RasterMetadata metadata, double value) throws IOException {
        if (metadata.isNoData(value)) throw new IOException("Valid output sample collides with NoData");
    }

    private static int readSide(int bands) {
        return Math.min(READ_SIDE, (int) Math.sqrt(Window.MAX_SAMPLES / bands));
    }

    private record Interpolation(RasterSource source, RasterGrid input, RasterGrid target, RasterMetadata metadata,
            boolean bilinear, boolean replaceNoData) {
        RasterSamples read(Window requested) throws IOException {
            var output = samples(metadata, requested);
            if (source.hasMask()) output.mask = new byte[output.size() / metadata.bandCount()];
            // Intersect by target pixel centres. Outside centres receive the missing value.
            IntToDoubleFunction xs = target::centerX;
            IntToDoubleFunction ys = row -> -target.centerY(row);
            var geo = input.reference();
            int left = firstCenter(xs, requested.column(), requested.right(), geo.west());
            int right = firstCenter(xs, left, requested.right(), geo.east());
            int top = firstCenter(ys, requested.row(), requested.bottom(), -geo.north());
            int bottom = firstCenter(ys, top, requested.bottom(), -geo.south());
            if (left != requested.column() || right != requested.right()
                    || top != requested.row() || bottom != requested.bottom()) {
                if (metadata.noData().isPresent() || output.mask == null) {
                    for (int i = 0; i < output.size(); i++) missing(output, metadata, i);
                }
            }
            if (left < right && top < bottom) {
                render(new Window(left, top, right - left, bottom - top), requested, output);
            }
            return output;
        }

        private void render(Window part, Window requested, RasterSamples output) throws IOException {
            int x0 = Math.max(0, column(part.column()));
            int y0 = Math.max(0, row(part.row()));
            int x1 = Math.min(input.width() - 1, column(part.right() - 1) + (bilinear ? 1 : 0)) + 1;
            int y1 = Math.min(input.height() - 1, row(part.bottom() - 1) + (bilinear ? 1 : 0)) + 1;
            int bands = metadata.bandCount();
            int side = readSide(bands);
            if (x1 - x0 > side || y1 - y0 > side) {
                if (x1 - x0 >= y1 - y0) {
                    int left = part.width() / 2;
                    render(new Window(part.column(), part.row(), left, part.height()), requested, output);
                    render(new Window(part.column() + left, part.row(), part.width() - left, part.height()),
                            requested, output);
                } else {
                    int top = part.height() / 2;
                    render(new Window(part.column(), part.row(), part.width(), top), requested, output);
                    render(new Window(part.column(), part.row() + top, part.width(), part.height() - top),
                            requested, output);
                }
                return;
            }
            int width = x1 - x0, height = y1 - y0;
            var pixels = source.readBands(x0, y0, width, height);
            var inputMetadata = source.metadata();
            double[] xWeights = bilinear ? new double[4] : null;
            double[] yWeights = bilinear ? new double[4] : null;
            double[] values = bilinear ? new double[4] : null;
            for (int row = part.row(); row < part.bottom(); row++) {
                AxisWeights vertical = bilinear ? rowWeights(row) : null;
                int j = (vertical == null ? row(row) : vertical.index()) - y0;
                int out = ((row - requested.row()) * requested.width() + part.column() - requested.column()) * bands;
                for (int col = part.column(); col < part.right(); col++, out += bands) {
                    if (bilinear) {
                        AxisWeights horizontal = columnWeights(col);
                        bilinear(pixels, width, height, horizontal.index() - x0, j, horizontal, vertical,
                                output, out, inputMetadata, values, xWeights, yWeights);
                    } else {
                        int in = (j * width + column(col) - x0) * bands;
                        if (output.mask != null) {
                            output.mask[out / bands] = pixels.mask[in / bands];
                            if (!pixels.validPixel(in / bands)) {
                                pixels.copy(in, output, out, bands);
                                continue;
                            }
                        }
                        if (replaceNoData) {
                            for (int band = 0; band < bands; band++) {
                                double value = pixels.value(in + band);
                                if (inputMetadata.isValidSample(value)) {
                                    checkCollision(metadata, value);
                                    pixels.copy(in + band, output, out + band, 1);
                                } else {
                                    missing(output, metadata, out + band);
                                }
                            }
                        } else {
                            pixels.copy(in, output, out, bands);
                        }
                    }
                }
            }
        }

        private void bilinear(RasterSamples inputSamples, int width, int height, int x, int y,
                AxisWeights horizontal, AxisWeights vertical,
                RasterSamples output, int out, RasterMetadata inputMetadata,
                double[] values, double[] xWeights, double[] yWeights)
                throws IOException {
            int bands = metadata.bandCount();
            for (int band = 0; band < bands; band++) {
                int count = 0;
                for (int dy = 0; dy <= 1; dy++) {
                    int row = y + dy;
                    if (row >= height) continue;
                    double wy = dy == 0 ? vertical.lower() : vertical.upper();
                    if (wy <= 0) continue;
                    for (int dx = 0; dx <= 1; dx++) {
                        int col = x + dx;
                        if (col >= width) continue;
                        double wx = dx == 0 ? horizontal.lower() : horizontal.upper();
                        if (wx <= 0) continue;
                        double value = inputSamples.value((row * width + col) * bands + band);
                        if (inputSamples.validPixel(row * width + col) && inputMetadata.isValidSample(value)) {
                            values[count] = value;
                            xWeights[count] = wx;
                            yWeights[count++] = wy;
                        }
                    }
                }
                if (count == 0) {
                    missing(output, metadata, out + band);
                } else {
                    if (output.mask != null) output.mask[out / bands] = -1;
                    double value = RasterMath.mean(values, xWeights, yWeights, count);
                    checkCollision(metadata, value);
                    output.doubles()[out + band] = value;
                }
            }
        }

        private int column(int index) {
            return bilinear ? columnWeights(index).index() : input.column(target.centerX(index));
        }

        private int row(int index) {
            return bilinear ? rowWeights(index).index() : input.row(target.centerY(index));
        }

        private AxisWeights columnWeights(int index) {
            return input.columnWeights(target.centerX(index));
        }

        private AxisWeights rowWeights(int index) {
            return input.rowWeights(target.centerY(index));
        }

        private static int firstCenter(IntToDoubleFunction centres, int first, int end, double boundary) {
            while (first < end) {
                int mid = first + (end - first) / 2;
                if (centres.applyAsDouble(mid) < boundary) first = mid + 1;
                else end = mid;
            }
            return first;
        }
    }

    /** Target-cell indices of the source's north-west edge, and fine cells per target cell. */
    private record MaxMapping(long x, long y, int factorX, int factorY, int sourceWidth, int sourceHeight) {
        static MaxMapping between(RasterGrid source, RasterGrid target) {
            var from = source.reference();
            var to = target.reference();
            return new MaxMapping(offset(from.west(), to.west(), to.stepX()),
                    offset(from.north(), to.north(), to.stepY()),
                    factor(to.stepX() / from.stepX()), factor(to.stepY() / from.stepY()),
                    source.width(), source.height());
        }

        private static int factor(double ratio) {
            double rounded = Math.rint(ratio);
            if (!(rounded >= 1 && rounded <= Integer.MAX_VALUE && RasterMath.near(ratio, rounded))) {
                throw new IllegalArgumentException("Max requires an integer resolution factor in both axes");
            }
            return (int) rounded;
        }

        private static int clippedFine(int targetEdge, long offset, int factor, int sourceSize) {
            long position = targetEdge - offset;
            if (position <= 0) return 0;
            if (position > (sourceSize - 1L) / factor) return sourceSize;
            return (int) (position * factor);
        }
    }

    private static RasterSamples maximum(RasterSource source, RasterMetadata metadata, MaxMapping map,
            Window target) throws IOException {
        var output = samples(metadata, target);
        var seen = new BitSet(output.size());
        if (source.hasMask()) output.mask = new byte[output.size() / metadata.bandCount()];
        int left = MaxMapping.clippedFine(target.column(), map.x, map.factorX, map.sourceWidth);
        int right = MaxMapping.clippedFine(target.right(), map.x, map.factorX, map.sourceWidth);
        int top = MaxMapping.clippedFine(target.row(), map.y, map.factorY, map.sourceHeight);
        int bottom = MaxMapping.clippedFine(target.bottom(), map.y, map.factorY, map.sourceHeight);
        int bands = metadata.bandCount();
        int side = readSide(bands);
        var original = source.metadata();
        for (int y = top; y < bottom;) {
            int height = Math.min(side, bottom - y);
            for (int x = left; x < right;) {
                int width = Math.min(side, right - x);
                var samples = source.readBands(x, y, width, height);
                for (int row = 0; row < height; row++) {
                    int targetRow = (int) (map.y + (y + row) / map.factorY - target.row());
                    for (int col = 0; col < width; col++) {
                        int targetCol = (int) (map.x + (x + col) / map.factorX - target.column());
                        if (!samples.validPixel(row * width + col)) continue;
                        int in = (row * width + col) * bands;
                        int out = (targetRow * target.width() + targetCol) * bands;
                        for (int band = 0; band < bands; band++, in++, out++) {
                            double value = samples.value(in);
                            if (original.isValidSample(value)
                                    && (!seen.get(out) || Double.compare(value, output.value(out)) > 0)) {
                                samples.copy(in, output, out, 1);
                                seen.set(out);
                            }
                        }
                    }
                }
                x += width;
            }
            y += height;
        }
        for (int i = 0; i < output.size(); i++) {
            if (seen.get(i)) {
                checkCollision(metadata, output.value(i));
                if (output.mask != null) output.mask[i / bands] = -1;
            } else if (output.mask == null || metadata.noData().isPresent()) missing(output, metadata, i);
        }
        return output;
    }
}
