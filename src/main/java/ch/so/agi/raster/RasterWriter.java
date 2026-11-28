package ch.so.agi.raster;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.math.BigDecimal;
import java.math.MathContext;
import java.nio.channels.FileChannel;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Writes tiled TIFF, BigTIFF and COG in little-endian, pixel-interleaved order. */
public final class RasterWriter {
    public enum Container { AUTO, CLASSIC, BIGTIFF }

    public enum Overview { NEAREST, AVERAGE }

    public record Options(Container container, boolean cog, TiffCompression compression, int predictor,
            int tileWidth, int tileHeight, Overview overview, boolean replaceExisting) {
        public static final Options DEFAULT = new Options(
                Container.AUTO, false, TiffCompression.DEFLATE, 1, 256, 256, Overview.NEAREST, false);

        public Options {
            Objects.requireNonNull(container);
            Objects.requireNonNull(compression);
            Objects.requireNonNull(overview);
            if (tileWidth <= 0 || tileHeight <= 0 || tileWidth % 16 != 0 || tileHeight % 16 != 0) {
                throw new IllegalArgumentException("TIFF tile dimensions must be positive multiples of 16");
            }
        }
    }

    @FunctionalInterface
    public interface Tiles {
        /** Supplies all bands, pixel-interleaved, for an in-bounds tile of the given actual size. */
        RasterSamples read(int column, int row, int width, int height) throws IOException;
    }

    private RasterWriter() {}

    /** Copies the original resolution and metadata. The caller owns the reader. */
    public static void write(Path target, RasterReader source, Options options) throws IOException {
        write(target, source.metadata(), options, source::readBands, source.localSource());
    }

    /**
     * Writes a tiled raster from a stable tile source. The full-resolution pass uses tile row order.
     * COG overview generation first requests source tiles in groups of up to 2x2 tiles.
     * The source must return every requested tile in the declared sample type and band order.
     */
    public static void write(Path target, RasterMetadata metadata, Options options, Tiles source) throws IOException {
        write(target, metadata, options, source, null);
    }

    private static void write(Path target, RasterMetadata metadata, Options options, Tiles source,
            LocalTiffSource input) throws IOException {
        checkInterrupted();
        Objects.requireNonNull(source);
        int tileBytes = validate(metadata, options);
        long codecBound = TiffBlockEncoder.maxLength(options.compression, tileBytes);
        if (codecBound > Integer.MAX_VALUE - 8L) {
            throw new IllegalArgumentException("Compressed TIFF tile exceeds Java array capacity");
        }
        target = target.toAbsolutePath();
        if (target.getParent() == null) throw new IOException("TIFF output must be a file");
        Path parent = target.getParent().toRealPath();
        target = parent.resolve(target.getFileName());
        if (Files.isDirectory(target, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("TIFF output must be a file");
        }
        checkTarget(target, input, options);
        var shapes = shapes(metadata, options);
        boolean big = options.container == Container.BIGTIFF;
        var layout = new TiffLayout(shapes, metadata, options, big, true);
        long upperBound = layout.upperBound((int) codecBound);
        if (options.container == Container.AUTO && upperBound > TiffLayout.CLASSIC_LIMIT) {
            layout = new TiffLayout(shapes, metadata, options, true, true);
        } else if (!big) {
            layout.checkEnd(layout.dataStart);
            if (options.compression == TiffCompression.NONE) layout.checkEnd(upperBound);
        }

        try (var temporary = new Temporary(Files.createTempFile(parent, ".raster-", ".tmp"))) {
            try (var output = FileChannel.open(temporary.path, StandardOpenOption.WRITE);
                    var encoder = new TiffBlockEncoder(metadata, options, tileBytes, (int) codecBound)) {
                layout.writeFront(output);
                long position = layout.dataStart;
                if (shapes.size() > 1) {
                    position = writeOverviews(output, layout, shapes, metadata, options, source, encoder, parent);
                }
                writeImage(output, layout, layout.directories.getFirst(), position, metadata, options, source, encoder);
            }
            checkInterrupted();
            checkTarget(target, input, options);
            if (options.replaceExisting) {
                Files.move(temporary.path, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } else {
                // This publishes atomically and fails if another writer has already created the target.
                try {
                    Files.createLink(target, temporary.path);
                } catch (UnsupportedOperationException unsupported) {
                    throw new IOException("Filesystem does not support atomic publication without replacement", unsupported);
                }
            }
        }
    }

    private static int validate(RasterMetadata metadata, Options options) {
        int bands = metadata.bandCount();
        int photo = metadata.photometricInterpretation();
        if (metadata.width() <= 0 || metadata.height() <= 0 || bands <= 0 || bands > 0xffff
                || metadata.bands().size() != bands) {
            throw new IllegalArgumentException("Invalid raster dimensions or band metadata");
        }
        boolean rgb = photo == 2;
        if ((photo != 0 && photo != 1 && !rgb)
                || (rgb && (metadata.sampleType() != SampleType.UInt8 || bands < 3 || bands > 4))
                || (metadata.alpha() != RasterMetadata.Alpha.NONE && (!rgb || bands != 4))) {
            throw new IllegalArgumentException("Unsupported TIFF photometric interpretation or alpha layout");
        }
        if (rgb && options.cog && options.overview == Overview.AVERAGE) {
            throw new IllegalArgumentException("RGB and RGBA require nearest-neighbor overviews");
        }
        if (!options.compression.supports(options.predictor, metadata.sampleType())) {
            throw new IllegalArgumentException("Unsupported TIFF predictor for sample type or compression");
        }
        if (options.cog) {
            if (options.tileWidth != options.tileHeight || options.tileWidth > 1024) {
                throw new IllegalArgumentException("COG requires square tiles of at most 1024 pixels per side");
            }
            if (metadata.geoReference().isEmpty() || metadata.geoKeys().shortValue(GeoKeys.MODEL).orElse(0) == 0) {
                throw new IllegalArgumentException("COG output requires a GeoTIFF grid and model key");
            }
        }
        long pixels = (long) options.tileWidth * options.tileHeight;
        int bytesPerPixel = metadata.sampleType().bytes() * bands;
        if (pixels > (Integer.MAX_VALUE - 8) / bytesPerPixel) {
            throw new IllegalArgumentException("TIFF tile exceeds Java array capacity");
        }
        return (int) (pixels * bytesPerPixel);
    }

    private static List<TiffLayout.Shape> shapes(RasterMetadata metadata, Options options) {
        var shapes = new ArrayList<TiffLayout.Shape>();
        int width = metadata.width(), height = metadata.height();
        shapes.add(TiffLayout.Shape.of(width, height, options));
        while (options.cog && (width > options.tileWidth || height > options.tileHeight)) {
            width = 1 + (width - 1) / 2;
            height = 1 + (height - 1) / 2;
            shapes.add(TiffLayout.Shape.of(width, height, options));
        }
        return shapes;
    }

    private static void checkTarget(Path target, LocalTiffSource input, Options options) throws IOException {
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
            if (input != null && Files.exists(target)) {
                Object targetKey = Files.readAttributes(target, BasicFileAttributes.class).fileKey();
                if ((input.fileKey() != null && input.fileKey().equals(targetKey))
                        || (Files.exists(input.path()) && Files.isSameFile(input.path(), target))) {
                    throw new IOException("TIFF input and output identify the same file");
                }
            }
            if (!options.replaceExisting) {
                throw new FileAlreadyExistsException(target.toString(), null, "TIFF output already exists");
            }
        }
    }

    private static long writeImage(FileChannel output, TiffLayout layout, TiffLayout.Directory directory,
            long position, RasterMetadata metadata, Options options, Tiles source, TiffBlockEncoder encoder) throws IOException {
        var shape = directory.shape();
        long tile = 0;
        for (int row = 0; row < shape.down(); row++) {
            int y = row * options.tileHeight;
            int height = Math.min(options.tileHeight, shape.height() - y);
            for (int column = 0; column < shape.across(); column++) {
                checkInterrupted();
                int x = column * options.tileWidth;
                int width = Math.min(options.tileWidth, shape.width() - x);
                var samples = tile(source, metadata, x, y, width, height);
                position = layout.writeTile(output, directory, tile++, position, encoder.encode(samples, width, height));
            }
        }
        return position;
    }

    static RasterSamples tile(Tiles source, RasterMetadata metadata, int x, int y, int width, int height)
            throws IOException {
        var samples = source.read(x, y, width, height);
        if (samples == null || samples.type() != metadata.sampleType()
                || samples.size() != width * height * metadata.bandCount()) {
            throw new IOException("Missing or mismatched tile at " + x + "," + y);
        }
        return samples;
    }

    /** Compressed temporary TIFF levels, following Hop CogOutput and OverviewPyramid. */
    private static long writeOverviews(FileChannel output, TiffLayout finalLayout, List<TiffLayout.Shape> shapes,
            RasterMetadata metadata, Options options, Tiles source, TiffBlockEncoder encoder, Path parent)
            throws IOException {
        try (var stores = new OverviewStores()) {
            for (int level = 1; level < shapes.size(); level++) {
                checkInterrupted();
                var stored = new Stored(new TiffLayout(List.of(shapes.get(level)), metadata, options, true, false),
                        Files.createTempFile(parent, ".raster-overview-", ".tmp"));
                stores.files.add(stored);
                var layout = stored.layout;
                try (var file = FileChannel.open(stored.path, StandardOpenOption.WRITE);
                        var preceding = level == 1 ? null : RasterReader.open(stores.files.get(level - 2).path)) {
                    layout.writeFront(file);
                    Tiles previous = preceding == null ? source : preceding::readBands;
                    var previousShape = shapes.get(level - 1);
                    writeImage(file, layout, layout.directories.getFirst(), layout.dataStart, metadata, options,
                            (x, y, w, h) -> overviewTile(previous, previousShape, metadata, options, x, y, w, h), encoder);
                }
            }

            long position = finalLayout.dataStart;
            for (int level = shapes.size() - 1; level >= 1; level--) {
                checkInterrupted();
                var stored = stores.files.get(level - 1);
                var directory = finalLayout.directories.get(level);
                try (var input = new LocalTiffSource(FileChannel.open(stored.path, StandardOpenOption.READ), stored.path, null)) {
                    long from = stored.layout.dataStart;
                    long size = input.size() - from;
                    finalLayout.checkEnd(TiffLayout.add(position, size));
                    output.position(position);
                    while (size > 0) {
                        checkInterrupted();
                        long copied = input.channel().transferTo(from, size, output);
                        if (copied <= 0) throw new IOException("TIFF overview copy made no progress");
                        from += copied;
                        size -= copied;
                    }
                    var sourceDirectory = stored.layout.directories.getFirst();
                    for (long tile = 0; tile < directory.shape().tiles(); tile++) {
                        checkInterrupted();
                        long bytes = stored.layout.tileSize(input, sourceDirectory, tile);
                        finalLayout.writeIndex(output, directory, tile, position, bytes);
                        position += bytes;
                    }
                }
            }
            return position;
        }
    }

    private static RasterSamples overviewTile(Tiles source, TiffLayout.Shape previous, RasterMetadata metadata,
            Options options, int x, int y, int width, int height) throws IOException {
        int bands = metadata.bandCount();
        var target = new RasterSamples(metadata.sampleType(), width * height * bands);
        double[] valid = options.overview == Overview.AVERAGE ? new double[4] : null;
        // Source tile dimensions are even, so each 2x2 sample group belongs to one quadrant.
        for (int dy = 0; dy < 2; dy++) {
            long originY = 2L * y + (long) dy * options.tileHeight;
            if (originY >= previous.height()) break;
            int rows = Math.min(options.tileHeight, previous.height() - (int) originY);
            for (int dx = 0; dx < 2; dx++) {
                long originX = 2L * x + (long) dx * options.tileWidth;
                if (originX >= previous.width()) break;
                int columns = Math.min(options.tileWidth, previous.width() - (int) originX);
                var samples = tile(source, metadata, (int) originX, (int) originY, columns, rows);
                for (int row = 0; row < rows; row += 2) {
                    for (int col = 0; col < columns; col += 2) {
                        int from = (row * columns + col) * bands;
                        int to = ((dy * (options.tileHeight / 2) + row / 2) * width
                                + dx * (options.tileWidth / 2) + col / 2) * bands;
                        if (valid == null) {
                            samples.copy(from, target, to, bands);
                        } else {
                            for (int band = 0; band < bands; band++) {
                                int count = 0;
                                for (int j = row; j < Math.min(row + 2, rows); j++) {
                                    for (int i = col; i < Math.min(col + 2, columns); i++) {
                                        double value = samples.value((j * columns + i) * bands + band);
                                        if (metadata.isValidSample(value)) valid[count++] = value;
                                    }
                                }
                                putAverage(target, to + band, valid, count, metadata);
                            }
                        }
                    }
                }
            }
        }
        return target;
    }

    private static void putAverage(RasterSamples target, int index, double[] values, int count, RasterMetadata metadata)
            throws IOException {
        if (count == 0) {
            target.putValue(index, metadata.noData().orElse(Double.NaN));
            return;
        }
        double sum = values[0], correction = 0;
        double min = sum, max = sum;
        for (int i = 1; i < count; i++) {
            double value = values[i], next = sum + value;
            correction += Math.abs(sum) >= Math.abs(value) ? (sum - next) + value : (value - next) + sum;
            sum = next;
            min = Math.min(min, value);
            max = Math.max(max, value);
        }
        double mean = (sum + correction) / count;
        if (!Double.isFinite(mean)) {
            // Fall back only when the intermediate sum exceeds Float64's range.
            BigDecimal exact = new BigDecimal(values[0]);
            for (int i = 1; i < count; i++) exact = exact.add(new BigDecimal(values[i]));
            mean = exact.divide(BigDecimal.valueOf(count), MathContext.DECIMAL128).doubleValue();
        }
        mean = Math.clamp(mean, min, max);
        target.putValue(index, metadata.sampleType().floatingPoint() ? mean : Math.rint(mean));
        if (metadata.isNoData(target.value(index))) throw new IOException("Overview average collides with NoData");
    }

    private static void checkInterrupted() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("TIFF write interrupted");
    }

    private record Temporary(Path path) implements AutoCloseable {
        @Override public void close() throws IOException { Files.deleteIfExists(path); }
    }

    private record Stored(TiffLayout layout, Path path) {}

    private static final class OverviewStores implements AutoCloseable {
        final List<Stored> files = new ArrayList<>();

        @Override public void close() throws IOException {
            IOException first = null;
            for (Stored stored : files) {
                try {
                    Files.deleteIfExists(stored.path);
                } catch (IOException e) {
                    if (first == null) first = e;
                    else first.addSuppressed(e);
                }
            }
            if (first != null) throw first;
        }
    }
}
