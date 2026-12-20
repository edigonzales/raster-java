package ch.so.agi.raster;

import ch.so.agi.crs.GeoKeys;
import java.io.Closeable;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Writes tiled TIFF, BigTIFF and COG in little-endian, pixel-interleaved order.
 * Files are staged in the destination directory. Publication requires hard
 * links for new files or atomic move for replacement. Independent writes to
 * different targets may run concurrently with thread-safe input sources.
 * JPEG requires UInt8 RGB with exactly three bands, no NoData and predictor 1.
 * It writes lossy YCbCr 4:2:0, replicating the edge for partial tiles. COG
 * overviews are reduced from lossless intermediate levels before encoding.
 */
public final class RasterWriter {
    /** TIFF offset format. */
    public enum Container {
        /** Choose using an upper bound on the encoded file size. */
        AUTO,
        /** Require Classic TIFF with 32-bit offsets. */
        CLASSIC,
        /** Use BigTIFF with 64-bit offsets. */
        BIGTIFF
    }

    /** Reduction of successive 2 by 2 groups for COG output. */
    public enum Overview {
        /** Take the top left pixel, including NoData. */
        NEAREST,
        /** Average finite non-NoData values per numeric band, rounding integers to nearest even on ties. */
        AVERAGE
    }

    /**
     * Immutable output settings. The writer checks compatibility with the raster.
     * @param container offset format
     * @param cog write a Cloud Optimized GeoTIFF with internal overviews as needed
     * @param compression tile compression, JPEG explicitly selects lossy RGB encoding
     * @param predictor 1 for none, 2 for compressed integers, 3 for compressed floating point
     * @param tileWidth positive multiple of 16, at most 1024 for COG
     * @param tileHeight positive multiple of 16, equal to the width for COG
     * @param overview reduction used for COG, RGB requires nearest
     * @param replaceExisting allow atomic replacement of an existing target
     * @param zstdLevel ZSTD only: 1 for fast search, 2 for denser search, 3 for
     *        the default search across blocks with a frame checksum. Use 0 with other codecs. Levels 1 and 2
     *        trade larger files and no optional frame checksum for speed.
     * @param sparse omit implicit NoData or zero tiles (GDAL extension)
     * @param jpegQuality 1 through 100 for JPEG (lossy even at 100), zero for other codecs
     */
    public record Options(Container container, boolean cog, TiffCompression compression, int predictor,
            int tileWidth, int tileHeight, Overview overview, boolean replaceExisting, int zstdLevel, int jpegQuality,
            boolean sparse) {
        /** Creates a dense file with explicit codec settings.
         * @param container requested container
         * @param cog cloud layout
         * @param compression codec
         * @param predictor TIFF predictor
         * @param tileWidth tile width
         * @param tileHeight tile height
         * @param overview overview filter
         * @param replaceExisting allow replacement
         * @param zstdLevel ZSTD strategy
         * @param jpegQuality JPEG quality
         */
        public Options(Container container, boolean cog, TiffCompression compression, int predictor,
                int tileWidth, int tileHeight, Overview overview, boolean replaceExisting, int zstdLevel, int jpegQuality) {
            this(container, cog, compression, predictor, tileWidth, tileHeight, overview, replaceExisting,
                    zstdLevel, jpegQuality, false);
        }

        /** {@return settings with GDAL sparse tiles enabled} */
        public Options withSparse() {
            return new Options(container, cog, compression, predictor, tileWidth, tileHeight, overview,
                    replaceExisting, zstdLevel, jpegQuality, true);
        }

        /** Automatic container, ordinary TIFF, DEFLATE without prediction, 256 by 256 tiles, no replacement. */
        public static final Options DEFAULT = new Options(
                Container.AUTO, false, TiffCompression.DEFLATE, 1, 256, 256, Overview.NEAREST, false);

        /**
         * Uses level 3 for ZSTD and the default settings for other codecs.
         * @param container offset format
         * @param cog enable Cloud Optimized GeoTIFF layout
         * @param compression tile compression, JPEG explicitly selects lossy RGB encoding
         * @param predictor TIFF predictor
         * @param tileWidth tile width in pixels
         * @param tileHeight tile height in pixels
         * @param overview reduction used for COG
         * @param replaceExisting allow atomic replacement
         */
        public Options(Container container, boolean cog, TiffCompression compression, int predictor,
                int tileWidth, int tileHeight, Overview overview, boolean replaceExisting) {
            this(container, cog, compression, predictor, tileWidth, tileHeight, overview, replaceExisting,
                    compression == TiffCompression.ZSTD ? 3 : 0);
        }

        /**
         * Uses quality 85 for JPEG. Other codecs retain the specified ZSTD setting.
         * @param container offset format
         * @param cog write a cloud optimized file
         * @param compression tile compression
         * @param predictor predictor number
         * @param tileWidth tile width
         * @param tileHeight tile height
         * @param overview reduction method
         * @param replaceExisting allow atomic replacement
         * @param zstdLevel 1 to 3 for ZSTD, otherwise zero
         */
        public Options(Container container, boolean cog, TiffCompression compression, int predictor,
                int tileWidth, int tileHeight, Overview overview, boolean replaceExisting, int zstdLevel) {
            this(container, cog, compression, predictor, tileWidth, tileHeight, overview, replaceExisting,
                    zstdLevel, compression == TiffCompression.JPEG ? 85 : 0);
        }

        /**
         * Checks tile dimensions and compression level.
         * @throws IllegalArgumentException for invalid tile dimensions or an incompatible level
         */
        public Options {
            Objects.requireNonNull(container);
            Objects.requireNonNull(compression);
            Objects.requireNonNull(overview);
            if (compression == TiffCompression.ZSTD ? zstdLevel < 1 || zstdLevel > 3 : zstdLevel != 0) {
                throw new IllegalArgumentException("ZSTD level must be 1, 2 or 3 for ZSTD and 0 for other codecs");
            }
            if (compression == TiffCompression.JPEG ? jpegQuality < 1 || jpegQuality > 100 : jpegQuality != 0) {
                throw new IllegalArgumentException("JPEG quality must be 1 to 100 for JPEG and 0 for other codecs");
            }
            if (tileWidth <= 0 || tileHeight <= 0 || tileWidth % 16 != 0 || tileHeight % 16 != 0) {
                throw new IllegalArgumentException("TIFF tile dimensions must be positive multiples of 16");
            }
        }
    }

    /**
     * Supplies reproducible raw values for a computed raster. Requests are
     * synchronous. Keep each returned buffer stable until the writer has
     * consumed it. A COG with overviews requires two passes over the data.
     */
    @FunctionalInterface
    public interface Tiles {
        /**
         * Supplies an in-bounds tile. Border requests use the actual unpadded size.
         * @param column zero-based first column
         * @param row zero-based first row
         * @param width positive column count
         * @param height positive row count
         * @return all bands in pixel-interleaved row order and in the declared type
         * @throws IOException if the requested tile cannot be supplied
         */
        RasterSamples read(int column, int row, int width, int height) throws IOException;
    }

    private RasterWriter() {}

    /**
     * Streams a reader or operation result, retaining raw values (except JPEG) and supported
     * metadata. All original readers and their file aliases are protected from
     * replacement. The caller keeps the readers open until this method returns.
     * @param target output file in an existing directory
     * @param source reader or derived view
     * @param options output encoding and replacement policy
     * @throws IllegalArgumentException for unsupported output settings or raster layout
     * @throws IOException for source, encoding or atomic publication failures
     */
    public static void write(Path target, RasterSource source, Options options) throws IOException {
        write(target, source, options, 1);
    }

    /**
     * Reads and encodes independent tiles concurrently, publishing them in row order.
     * Each worker reuses its input buffers and encoder. Parallel writes keep
     * up to two output buffers per worker for uncompressed tiles, or one per
     * worker plus one extra for compressed tiles. The caller keeps all readers
     * open and stable until the write completes.
     * @param target output file in an existing directory
     * @param source reader or derived view supporting independent window reads
     * @param options output encoding and replacement policy
     * @param workers positive maximum parallelism, capped at available processors
     * @throws IllegalArgumentException for invalid parallelism, output settings or raster layout
     * @throws IOException for source, encoding or atomic publication failures
     */
    public static void write(Path target, RasterSource source, Options options, int workers) throws IOException {
        if (workers < 1) throw new IllegalArgumentException("Worker count must be positive");
        var inputs = source.inputs();
        write(target, source.metadata(), options, tiles(source), inputs,
                Math.min(workers, Runtime.getRuntime().availableProcessors()), null, source.hasMask());
    }

    /**
     * Writes computed tiles in row order. For COG overviews a preliminary pass
     * requests tiles in groups of up to 2 by 2. The caller must prevent replacement
     * of any input files hidden inside the callback. Use the source overload when
     * streaming a reader or operation result. This overload takes raw values
     * only, even for samples returned by a reader. Pass a MaskTiles callback
     * or a RasterSource to include a mask.
     * @param target output file in an existing directory
     * @param metadata logical grid and bands
     * @param options output encoding and replacement policy
     * @param source stable generator for all requested tiles
     * @throws IllegalArgumentException for unsupported output settings or raster layout
     * @throws IOException for source, encoding or atomic publication failures
     */
    public static void write(Path target, RasterMetadata metadata, Options options, Tiles source) throws IOException {
        Objects.requireNonNull(source);
        write(target, metadata, options, (x, y, w, h, work) -> {
            var data = source.read(x, y, w, h);
            return data == null || data.mask == null ? data : new RasterSamples(data, null);
        }, List.of(), 1, null, false);
    }

    /** Supplies one explicit mask byte (0 or 255) per pixel in row order. */
    @FunctionalInterface
    public interface MaskTiles {
        /** Reads the explicit mask for a data tile.
         * @param x first column
         * @param y first row
         * @param w actual width
         * @param h actual height
         * @return mask for this window
         * @throws IOException on read failure
         */
        byte[] read(int x, int y, int w, int h) throws IOException;
    }

    /** Serial computed output including a reproducible explicit mask.
     * @param target output file, distinct from any callback inputs
     * @param metadata grid and bands
     * @param options encoding and publication settings
     * @param source sample callback
     * @param mask validity callback
     * @throws IOException for invalid tiles or I/O failure
     */
    public static void write(Path target, RasterMetadata metadata, Options options, Tiles source, MaskTiles mask)
            throws IOException {
        write(target, metadata, options, (x, y, w, h, work) -> {
            var values = source.read(x, y, w, h);
            if (values == null) throw new IOException("Missing samples");
            byte[] validity = mask.read(x, y, w, h);
            checkMask(validity, w * h);
            return new RasterSamples(values, validity);
        }, List.of(), 1, null, true);
    }

    private static void checkMask(byte[] mask, int count) throws IOException {
        if (mask == null || mask.length != count) throw new IOException("Missing or mismatched mask");
        for (byte b : mask) if (b != 0 && b != -1) throw new IOException("Mask must contain 0 or 255");
    }

    // Internal tiles can use the worker's storage until the next read.
    @FunctionalInterface
    interface TileReader {
        RasterSamples read(int x, int y, int width, int height, RasterReader.ReadBuffers work) throws IOException;
    }

    private static TileReader tiles(RasterSource source) {
        if (source instanceof RasterMosaic mosaic) return mosaic::read;
        if (source instanceof RasterReader reader) {
            return (x, y, w, h, work) -> reader.readBands(x, y, w, h, null, work);
        }
        return (x, y, w, h, work) -> source.readBands(x, y, w, h);
    }

    static void write(Path target, RasterMetadata metadata, Options options, TileReader source,
            List<LocalTiffSource.Identity> inputs, int workers, Closeable resources, boolean masked) throws IOException {
        checkInterrupted();
        int tileBytes = validate(metadata, options);
        long codecBound = TiffBlockEncoder.maxLength(options, tileBytes);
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
        checkTarget(target, inputs, options);
        var shapes = shapes(metadata, options);
        boolean big = options.container == Container.BIGTIFF;
        var layout = new TiffLayout(shapes, metadata, options, big, true, masked);
        long upperBound = layout.upperBound((int) codecBound);
        if (options.container == Container.AUTO && upperBound > TiffLayout.CLASSIC_LIMIT) {
            layout = new TiffLayout(shapes, metadata, options, true, true, masked);
        } else if (!big) {
            layout.checkEnd(layout.dataStart);
            // Sparse blocks can be absent. The per-tile check still guards every actual write.
            if (options.compression == TiffCompression.NONE && !options.sparse) layout.checkEnd(upperBound);
        }

        try (var temporary = new Temporary(Files.createTempFile(parent, ".raster-", ".tmp"))) {
            try (resources; var output = FileChannel.open(temporary.path, StandardOpenOption.WRITE);
                    var encoders = new Encoders((int) Math.min(workers, shapes.getFirst().tiles()),
                            tileBytes, (int) codecBound)) {
                layout.writeFront(output);
                long position = layout.dataStart;
                if (shapes.size() > 1) {
                    position = writeOverviews(output, layout, shapes, metadata, options, source, encoders, parent);
                }
                writeImage(output, layout, layout.directories.getFirst(), position, metadata, options, source, encoders);
            }
            checkInterrupted();
            checkTarget(target, inputs, options);
            checkInterrupted();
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

    static int validate(RasterMetadata metadata, Options options) {
        int bands = metadata.bandCount();
        int photo = metadata.photometricInterpretation();
        if (bands > 0xffff) throw new IllegalArgumentException("Too many TIFF bands");
        boolean rgb = photo == 2;
        if ((photo != 0 && photo != 1 && !rgb)
                || (rgb && (metadata.sampleType() != SampleType.UInt8 || bands < 3 || bands > 4))
                || (metadata.alpha() != RasterMetadata.Alpha.NONE && (!rgb || bands != 4))) {
            throw new IllegalArgumentException("Unsupported TIFF photometric interpretation or alpha layout");
        }
        for (int i = 0; i < bands; i++) {
            var band = metadata.bands().get(i);
            if (band.colorInterpretation().isEmpty()) continue;
            String role = band.colorInterpretation().get();
            boolean supported = switch (role) {
                case "Red" -> !rgb || i == 0;
                case "Green" -> !rgb || i == 1;
                case "Blue" -> !rgb || i == 2;
                case "Gray", "Undefined" -> !rgb;
                case "Alpha" -> i == 3 && metadata.alpha() != RasterMetadata.Alpha.NONE;
                default -> false;
            };
            if (!supported) throw new IllegalArgumentException("Unsupported color interpretation for band " + i + ": " + role);
        }
        if (options.compression == TiffCompression.JPEG && (!rgb || bands != 3 || metadata.noData().isPresent()
                || options.tileWidth > 65535 || options.tileHeight > 65535)) {
            throw new IllegalArgumentException("JPEG requires three UInt8 RGB bands without NoData and tiles below 65536");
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

    private static void checkTarget(Path target, List<LocalTiffSource.Identity> inputs, Options options) throws IOException {
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
            for (var input : inputs) checkAlias(target, input);
            if (!options.replaceExisting) {
                throw new FileAlreadyExistsException(target.toString(), null, "TIFF output already exists");
            }
        }
    }

    static void checkAlias(Path target, LocalTiffSource.Identity input) throws IOException {
        if (input == null || !Files.exists(target)) return;
        Object targetKey = Files.readAttributes(target, BasicFileAttributes.class).fileKey();
        if ((input.fileKey() != null && input.fileKey().equals(targetKey))
                || (Files.exists(input.path()) && Files.isSameFile(input.path(), target))) {
            throw new IOException("TIFF input and output identify the same file");
        }
    }

    private record Worker(TiffBlockEncoder encoder, RasterReader.ReadBuffers input) {}

    // Workers are exclusive during encoding. Only the output stays in flight
    // until the writer has published this tile in row order.
    private static final class Encoders implements AutoCloseable {
        final int workers, tileBytes, codecBound;
        final ArrayBlockingQueue<Worker> available;
        final List<ByteBuffer> outputs = new ArrayList<>();

        Encoders(int workers, int tileBytes, int codecBound) {
            this.workers = workers;
            available = new ArrayBlockingQueue<>(workers);
            this.tileBytes = tileBytes;
            this.codecBound = codecBound;
        }

        @Override public void close() {
            for (var worker : available) worker.encoder.close();
        }
    }

    private static long writeImage(FileChannel output, TiffLayout layout, TiffLayout.Directory directory,
            long position, RasterMetadata metadata, Options options, TileReader source, Encoders encoders) throws IOException {
        var shape = directory.shape();
        int count = (int) Math.min(encoders.workers, shape.tiles());
        var available = encoders.available;
        while (available.size() < count) {
            var encoder = new TiffBlockEncoder(metadata, options, encoders.tileBytes);
            available.add(new Worker(encoder, new RasterReader.ReadBuffers()));
        }
        // Compressed output can be much larger than a raw tile (e.g. JPEG).
        int extra = options.compression == TiffCompression.NONE ? count : 1;
        int limit = count == 1 ? 1 : (int) Math.min(shape.tiles(), (long) count + extra);
        while (encoders.outputs.size() < limit) encoders.outputs.add(ByteBuffer.allocate(encoders.codecBound));

        var maskDirectory = layout.maskFor(directory);
        var pending = new ArrayDeque<Future<Encoded>>();
        try (var pool = count == 1 ? null : Executors.newFixedThreadPool(count)) {
            long next = 0;
            for (long tile = 0; tile < shape.tiles(); tile++) {
                checkInterrupted();
                Encoded data;
                if (pool == null) {
                    data = encode(tile, shape, metadata, options, source, available.element(), encoders.outputs.getFirst());
                } else {
                    // Reuse an output slot only after writeTile has consumed it.
                    while (next < shape.tiles() && pending.size() < limit) {
                        long index = next++;
                        var target = encoders.outputs.get((int) (index % limit));
                        pending.add(pool.submit(() -> {
                            // At most count tasks can run, including this one.
                            var worker = available.remove();
                            try {
                                return encode(index, shape, metadata, options, source, worker, target);
                            } finally {
                                available.add(worker);
                            }
                        }));
                    }
                    data = pending.remove().get();
                }
                position = layout.writeTile(output, directory, tile, position, data.bytes);
                if (maskDirectory != null) {
                    if (data.mask == null) throw new IOException("Missing TIFF mask");
                    position = layout.writeTile(output, maskDirectory, tile, position, data.mask);
                } else if (data.mask != null) throw new IOException("Unexpected TIFF mask");
            }
            return position;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("Interrupted while writing TIFF");
        } catch (ExecutionException failure) {
            if (failure.getCause() instanceof IOException io) throw io;
            if (failure.getCause() instanceof RuntimeException runtime) throw runtime;
            if (failure.getCause() instanceof Error error) throw error;
            throw new IOException(failure.getCause());
        }
    }

    private record Encoded(ByteBuffer bytes, ByteBuffer mask) {}

    private static Encoded encode(long index, TiffLayout.Shape shape, RasterMetadata metadata, Options options,
            TileReader source, Worker worker, ByteBuffer output) throws IOException {
        int x = (int) (index % shape.across()) * options.tileWidth;
        int y = (int) (index / shape.across()) * options.tileHeight;
        int width = Math.min(options.tileWidth, shape.width() - x);
        int height = Math.min(options.tileHeight, shape.height() - y);
        var samples = tile(source, metadata, x, y, width, height, worker.input);
        ByteBuffer mask = samples.mask == null ? null : packMask(samples.mask, width, height, options);
        ByteBuffer bytes = options.sparse && implicit(samples, metadata) ? output.clear().limit(0)
                : worker.encoder.encode(samples, width, height, output);
        return new Encoded(bytes, mask);
    }

    static boolean implicit(RasterSamples samples, RasterMetadata metadata) {
        double fill = metadata.noData().orElse(0);
        if (Double.isNaN(fill)) return false; // Preserve NaN payloads.
        for (int i = 0; i < samples.size(); i++) {
            if (Double.compare(samples.value(i), fill) != 0) return false;
        }
        return true;
    }

    static ByteBuffer packMask(byte[] mask, int width, int height, Options options) throws IOException {
        checkMask(mask, width * height);
        var bytes = new java.io.ByteArrayOutputStream();
        int stride = options.tileWidth / 8;
        byte[] row = new byte[stride];
        try (var out = new java.util.zip.DeflaterOutputStream(bytes)) {
            for (int y = 0; y < options.tileHeight; y++) {
                java.util.Arrays.fill(row, (byte) 0);
                if (y < height) {
                    for (int x = 0; x < width; x++) {
                        if (mask[y * width + x] != 0) row[x / 8] |= (byte) (128 >>> (x & 7));
                    }
                }
                out.write(row);
            }
        }
        return ByteBuffer.wrap(bytes.toByteArray());
    }

    private static RasterSamples tile(TileReader source, RasterMetadata metadata, int x, int y, int width, int height,
            RasterReader.ReadBuffers work) throws IOException {
        var samples = source.read(x, y, width, height, work);
        if (samples == null || samples.type() != metadata.sampleType()
                || samples.size() != width * height * metadata.bandCount()) {
            throw new IOException("Missing or mismatched tile at " + x + "," + y);
        }
        return samples;
    }

    /** Temporary TIFF levels, following Hop CogOutput and OverviewPyramid. */
    private static long writeOverviews(FileChannel output, TiffLayout finalLayout, List<TiffLayout.Shape> shapes,
            RasterMetadata metadata, Options options, TileReader source, Encoders encoders, Path parent)
            throws IOException {
        // Build the pyramid losslessly. Encode each JPEG level only once, in final COG order.
        boolean jpeg = options.compression == TiffCompression.JPEG;
        var temporary = jpeg ? new Options(Container.BIGTIFF, false, TiffCompression.NONE, 1,
                options.tileWidth, options.tileHeight, options.overview, false) : options;
        try (var stores = new OverviewStores();
                var lossless = jpeg ? new Encoders(encoders.workers, encoders.tileBytes,
                        (int) TiffBlockEncoder.maxLength(temporary, encoders.tileBytes)) : null) {
            for (int level = 1; level < shapes.size(); level++) {
                checkInterrupted();
                var stored = new Stored(new TiffLayout(List.of(shapes.get(level)), metadata, temporary, true, false, finalLayout.masked),
                        Files.createTempFile(parent, ".raster-overview-", ".tmp"));
                stores.files.add(stored);
                var layout = stored.layout;
                try (var file = FileChannel.open(stored.path, StandardOpenOption.WRITE);
                        var preceding = level == 1 ? null : RasterReader.open(stores.files.get(level - 2).path)) {
                    layout.writeFront(file);
                    TileReader previous = preceding == null ? source : tiles(preceding);
                    var previousShape = shapes.get(level - 1);
                    writeImage(file, layout, layout.directories.getFirst(), layout.dataStart, metadata, temporary,
                            (x, y, w, h, work) -> overviewTile(previous, previousShape, metadata, options, x, y, w, h, work),
                            jpeg ? lossless : encoders);
                }
            }

            long position = finalLayout.dataStart;
            for (int level = shapes.size() - 1; level >= 1; level--) {
                checkInterrupted();
                var stored = stores.files.get(level - 1);
                var directory = finalLayout.directories.get(level);
                if (jpeg) {
                    try (var input = RasterReader.open(stored.path)) {
                        position = writeImage(output, finalLayout, directory, position, metadata, options,
                                tiles(input), encoders);
                    }
                    continue;
                }
                try (var input = new LocalTiffSource(FileChannel.open(stored.path, StandardOpenOption.READ), stored.path, null)) {
                    long from = stored.layout.dataStart;
                    long size = Math.max(0, input.size() - from);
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
                        if (finalLayout.masked) {
                            long maskSize = stored.layout.tileSize(input, stored.layout.maskFor(sourceDirectory), tile);
                            finalLayout.writeIndex(output, finalLayout.maskFor(directory), tile, position, maskSize);
                            position += maskSize;
                        }
                    }
                }
            }
            return position;
        }
    }

    private static RasterSamples overviewTile(TileReader source, TiffLayout.Shape previous, RasterMetadata metadata,
            Options options, int x, int y, int width, int height, RasterReader.ReadBuffers work) throws IOException {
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
                var samples = tile(source, metadata, (int) originX, (int) originY, columns, rows, work);
                if (samples.mask != null && target.mask == null) target.mask = new byte[width * height];
                for (int row = 0; row < rows; row += 2) {
                    for (int col = 0; col < columns; col += 2) {
                        int from = (row * columns + col) * bands;
                        int to = ((dy * (options.tileHeight / 2) + row / 2) * width
                                + dx * (options.tileWidth / 2) + col / 2) * bands;
                        if (valid == null) {
                            samples.copy(from, target, to, bands);
                            if (target.mask != null) target.mask[to / bands] = samples.mask[from / bands];
                        } else {
                            for (int band = 0; band < bands; band++) {
                                int count = 0;
                                for (int j = row; j < Math.min(row + 2, rows); j++) {
                                    for (int i = col; i < Math.min(col + 2, columns); i++) {
                                        double value = samples.value((j * columns + i) * bands + band);
                                        if (samples.validPixel(j * columns + i) && metadata.isValidSample(value)) valid[count++] = value;
                                    }
                                }
                                if (target.mask != null && count > 0) target.mask[to / bands] = -1;
                                if (count != 0 || metadata.sampleType().floatingPoint() || metadata.noData().isPresent()) {
                                    putAverage(target, to + band, valid, count, metadata);
                                }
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
        double mean = RasterMath.mean(values, count);
        target.putValue(index, metadata.sampleType().floatingPoint() ? mean : Math.rint(mean));
        if (metadata.isNoData(target.value(index))) throw new IOException("Overview average collides with NoData");
    }

    static void checkInterrupted() throws InterruptedIOException {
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
