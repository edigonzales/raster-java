package ch.so.agi.raster;

import static ch.so.agi.raster.RasterOperations.*;

import ch.so.agi.crs.CrsCatalog;
import ch.so.agi.crs.GeoKeys;
import ch.so.agi.raster.RasterGrid.Window;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * Lazy union of aligned local rasters, in increasing priority order.
 * Keep all inputs stable and finish concurrent reads before closing this source.
 * Reads retain at most one idle reader per processor and use one input at a time.
 * Missing or changed inputs fail when accessed. Index files must be trusted.
 */
public final class RasterMosaic extends RasterSource {
    record Entry(LocalTiffSource.Identity file, long size, long modified) {
        static Entry inspect(LocalTiffSource.Identity file) throws IOException {
            var attrs = Files.readAttributes(file.path(), BasicFileAttributes.class);
            if (!attrs.isRegularFile() || file.fileKey() != null && !file.fileKey().equals(attrs.fileKey())) {
                throw new IOException("Mosaic input changed: " + file.path());
            }
            return new Entry(file, attrs.size(), attrs.lastModifiedTime().to(java.util.concurrent.TimeUnit.NANOSECONDS));
        }

        LocalTiffSource.Identity verify() throws IOException {
            var attr = Files.readAttributes(file.path(), BasicFileAttributes.class);
            if (file.fileKey() != null && !file.fileKey().equals(attr.fileKey()) || !attr.isRegularFile()
                    || attr.size() != size || attr.lastModifiedTime().to(java.util.concurrent.TimeUnit.NANOSECONDS) != modified) {
                throw new IOException("Mosaic input changed: " + file.path());
            }
            return new LocalTiffSource.Identity(file.path(), attr.fileKey());
        }
    }

    final List<Entry> files;
    final List<Window> windows;
    private final RasterMetadata output;
    private final boolean masked;
    private final List<LocalTiffSource.Identity> inputs;
    final MosaicIndex tree;
    private final RasterReader.SharedBlocks cache = new RasterReader.SharedBlocks();
    private final ArrayDeque<RasterReader> idle = new ArrayDeque<>();
    private volatile boolean closed;

    RasterMosaic(List<Entry> files, List<Window> windows, RasterMetadata output,
            LocalTiffSource.Identity index, int[] order, boolean masked) {
        this.masked = masked;
        this.files = files;
        this.windows = windows;
        this.output = output;
        var paths = new ArrayList<LocalTiffSource.Identity>();
        for (var entry : files) paths.add(entry.file());
        if (index != null) paths.add(index);
        inputs = List.copyOf(paths);
        tree = new MosaicIndex(windows, order);
    }

    /** Opens local files in increasing priority order using the first NoData or NaN for floats.
     * @param inputs nonempty list of aligned rasters
     * @return caller-owned mosaic
     * @throws IOException for an unreadable input
     */
    public static RasterMosaic open(List<Path> inputs) throws IOException {
        return open(inputs, OptionalDouble.empty());
    }

    /** Opens an index created by {@link #writeIndex}. No TIFFs are opened until read.
     * @param index trusted local index with paths relative to its directory
     * @return caller-owned mosaic
     * @throws IOException for an unreadable or malformed index
     */
    public static RasterMosaic open(Path index) throws IOException {
        return MosaicIndex.open(index.toAbsolutePath());
    }

    /** Atomically saves the source list, metadata and spatial index without pixels.
     * @param target index file
     * @param replace allow replacing an existing index
     * @throws IOException if a source changed, the mosaic is closed or publication fails
     */
    public void writeIndex(Path target, boolean replace) throws IOException {
        checkOpen();
        MosaicIndex.write(this, target.toAbsolutePath(), replace);
    }

    @Override public boolean hasMask() { return masked; }
    @Override public RasterMetadata metadata() { return output; }
    @Override List<LocalTiffSource.Identity> inputs() { return inputs; }
    @Override void checkOpen() throws IOException {
        if (closed) throw new IOException("Mosaic is closed");
    }

    @Override public RasterSamples readBands(int x, int y, int w, int h) throws IOException {
        return read(x, y, w, h, new RasterReader.ReadBuffers());
    }

    /** Opens aligned files with the same overlap and gap rules as {@link RasterOperations#mosaic}.
     * @param inputs nonempty list of local files in increasing priority order
     * @param outputNoData explicit gap value or empty for the default
     * @return caller-owned mosaic
     * @throws IOException for unreadable inputs or unrepresentable values
     */
    public static RasterMosaic open(List<Path> inputs, OptionalDouble outputNoData) throws IOException {
        if (inputs.isEmpty()) {
            throw new IllegalArgumentException("Mosaic requires input files");
        }
        var catalog = CrsCatalog.load();
        var files = new ArrayList<Entry>();
        record Extent(int width, int height, double west, double north) {}
        var extents = new ArrayList<Extent>();
        boolean masked = false;
        RasterMetadata first = null;
        double west = Double.POSITIVE_INFINITY, north = Double.NEGATIVE_INFINITY;
        for (Path path : inputs) {
            RasterWriter.checkInterrupted();
            try (var reader = RasterReader.open(path)) {
                var data = reader.metadata();
                masked |= reader.hasMask();
                var grid = RasterGrid.from(data);
                if (first == null) first = data;
                requireCompatible(catalog.compare(first.geoKeys(), data.geoKeys()));
                var base = first.geoReference().orElseThrow();
                var ref = grid.reference();
                if (base.stepX() != ref.stepX() || base.stepY() != ref.stepY()
                        || base.scaleZ() != ref.scaleZ() || base.offsetZ() != ref.offsetZ()
                        || first.rasterType() != data.rasterType() || !sameKeys(first.geoKeys(), data.geoKeys())
                        || first.sampleType() != data.sampleType() || !first.bands().equals(data.bands())
                        || first.photometricInterpretation() != data.photometricInterpretation()
                        || first.alpha() != data.alpha()) {
                    throw new IllegalArgumentException("Incompatible mosaic grid, GeoKeys or bands: " + path);
                }
                if (data.photometricInterpretation() == 2
                        && !data.noData().equals(sentinel(first, first.sampleType(), outputNoData))) {
                    throw new IllegalArgumentException("RGB mosaic requires unchanged NoData");
                }
                west = Math.min(west, ref.west());
                north = Math.max(north, ref.north());
                files.add(Entry.inspect(reader.localSource()));
                extents.add(new Extent(grid.width(), grid.height(), ref.west(), ref.north()));
            }
        }
        var ref = first.geoReference().orElseThrow();
        int width = 0, height = 0;
        var windows = new ArrayList<Window>();
        for (var extent : extents) {
            long x = offset(extent.west(), west, ref.stepX());
            long y = offset(extent.north(), north, ref.stepY());
            if (x > Integer.MAX_VALUE || y > Integer.MAX_VALUE) {
                throw new IllegalArgumentException("Mosaic exceeds supported grid dimensions");
            }
            var window = new Window((int) x, (int) y, extent.width(), extent.height());
            width = Math.max(width, window.right());
            height = Math.max(height, window.bottom());
            windows.add(window);
        }
        var union = new RasterMetadata.GeoReference(west, north, Math.fma(width, ref.stepX(), west),
                Math.fma(height, ref.stepY(), north), ref.stepX(), ref.stepY(), ref.scaleZ(), ref.offsetZ());
        var output = first.withGrid(width, height, Optional.of(union), first.sampleType(),
                sentinel(first, first.sampleType(), outputNoData));
        RasterGrid.from(output);
        return new RasterMosaic(files, windows, output, null, null, masked);
    }

    private static boolean sameKeys(GeoKeys a, GeoKeys b) {
        return Arrays.equals(a.sortedDirectoryValues(), b.sortedDirectoryValues())
                && Arrays.equals(a.parameterValues(), b.parameterValues()) && a.asciiValues().equals(b.asciiValues());
    }

    private RasterReader acquire(LocalTiffSource.Identity file) throws IOException {
        RasterReader old;
        synchronized (idle) {
            for (var it = idle.iterator(); it.hasNext();) {
                var reader = it.next();
                if (file.equals(reader.localSource())) {
                    it.remove();
                    return reader;
                }
            }
            old = idle.poll();
        }
        if (old != null) old.close();
        var reader = RasterReader.open(file.path());
        if (file.fileKey() != null && !file.equals(reader.localSource())) {
            reader.close();
            throw new IOException("Mosaic input changed: " + file.path());
        }
        return reader;
    }

    @Override public void close() throws IOException {
        closed = true;
        IOException failure = null;
        for (var reader : idle) {
            try {
                reader.close();
            } catch (IOException e) {
                if (failure == null) failure = e;
                else failure.addSuppressed(e);
            }
        }
        idle.clear();
        if (failure != null) throw failure;
    }

    RasterSamples read(int x, int y, int width, int height, RasterReader.ReadBuffers work)
            throws IOException {
        checkOpen();
        var tile = new Window(x, y, width, height);
        tile.checkInside(output.width(), output.height());
        tile.sampleCount(output.bandCount());
        int[] hits = tree.query(tile);
        RasterSamples result = null;
        BitSet filled = null;
        int bands = output.bandCount();
        boolean rgb = output.photometricInterpretation() == 2;
        for (int i : hits) {
            var area = windows.get(i);
            int left = Math.max(area.column(), x), top = Math.max(area.row(), y);
            int right = Math.min(area.right(), tile.right()), bottom = Math.min(area.bottom(), tile.bottom());
            var entry = files.get(i);
            var reader = acquire(entry.verify());
            boolean reusable = false;
            try {
                var data = reader.metadata();
                var pixels = reader.readBands(left - area.column(), top - area.row(),
                        right - left, bottom - top, cache, work);
                reusable = true;
                if (result == null) {
                    if (right - left == width && bottom - top == height
                            && hits.length == 1 && !masked) {
                        normalize(pixels, data);
                        return pixels;
                    }
                    result = samples(output, tile);
                    filled = new BitSet(result.size());
                }
                int rowSize = (right - left) * bands;
                for (int row = top; row < bottom; row++) {
                    int in = (row - top) * rowSize;
                    int out = ((row - y) * width + left - x) * bands;
                    if (pixels.mask == null && (rgb || (!data.sampleType().floatingPoint() && data.noData().isEmpty()))) {
                        pixels.copy(in, result, out, rowSize);
                        filled.set(out, out + rowSize);
                    } else {
                        for (int j = 0; j < rowSize; j++) {
                            if (!pixels.validPixel((in + j) / bands)) continue;
                            if (rgb) {
                                pixels.copy(in + j, result, out + j, 1);
                                filled.set(out + j);
                                continue;
                            }
                            double value = pixels.value(in + j);
                            if (data.isValidSample(value)) {
                                result.putValue(out + j, value);
                                filled.set(out + j);
                            }
                        }
                    }
                }
            } finally {
                synchronized (idle) {
                    if (reusable && idle.size() < Runtime.getRuntime().availableProcessors()) idle.add(reader);
                    else reader.close();
                }
            }
        }
        if (result == null) result = samples(output, tile);
        if (masked) result.mask = new byte[width * height];
        for (int i = 0; i < result.size(); i++) {
            if (filled == null || !filled.get(i)) {
                if (!masked || output.noData().isPresent()) missing(result, output, i);
            } else {
                if (masked) result.mask[i / bands] = -1;
                if (!rgb && output.noData().isPresent()) checkCollision(output, result.value(i));
            }
        }
        if (masked && output.noData().isEmpty() && bands > 1 && filled != null) {
            for (int i = 0; i < result.size(); i++) {
                if (!filled.get(i) && result.validPixel(i / bands)) {
                    throw new IOException("Partially missing pixel requires explicit NoData (--nodata)");
                }
            }
        }
        return result;
    }

    private void normalize(RasterSamples samples, RasterMetadata data) throws IOException {
        if (data.photometricInterpretation() == 2) return;
        boolean same = output.noData().equals(data.noData());
        if (same && !data.sampleType().floatingPoint()) return;
        for (int i = 0; i < samples.size(); i++) {
            double value = samples.value(i);
            if (!data.isValidSample(value)) missing(samples, output, i);
            else if (!same) checkCollision(output, value);
        }
    }
}
