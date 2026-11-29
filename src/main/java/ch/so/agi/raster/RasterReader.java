package ch.so.agi.raster;

import io.airlift.compress.MalformedInputException;
import io.airlift.compress.zstd.ZstdInputStream;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;
import java.util.List;
import java.util.zip.Inflater;
import java.util.zip.InflaterInputStream;

/**
 * Reads TIFF and BigTIFF from a local file or public HTTP(S) URL.
 * Independent window reads can run concurrently. Call close after all reads have completed.
 * Immutable metadata remains available after close.
 */
public final class RasterReader implements AutoCloseable {
    private static final int BUFFER_BYTES = 64 * 1024;
    // RFC 1951: a match produces at most 258 bytes from at least two bits.
    private static final int MAX_DEFLATE_EXPANSION = 258 * Byte.SIZE / 2;
    private static final int MAX_ARRAY_LENGTH = Integer.MAX_VALUE - 8;

    private final TiffSource file;
    private final TiffDirectory.Images images;

    private RasterReader(TiffSource file, TiffDirectory.Images images) {
        this.file = file;
        this.images = images;
    }

    public static RasterReader open(Path path) throws IOException {
        path = path.toAbsolutePath();
        var attributes = Files.readAttributes(path, BasicFileAttributes.class);
        if (!attributes.isRegularFile()) {
            throw new IOException("Not a regular TIFF file: " + path);
        }
        return open(new LocalTiffSource(FileChannel.open(path, StandardOpenOption.READ),
                path, attributes.fileKey()));
    }

    LocalTiffSource localSource() {
        return file instanceof LocalTiffSource local ? local : null;
    }

    public static RasterReader open(URI uri) throws IOException {
        return open(uri, Duration.ofSeconds(15));
    }

    /** Opens a public HTTP(S) TIFF with a deadline per range request. */
    public static RasterReader open(URI uri, Duration timeout) throws IOException {
        return open(HttpRangeSource.open(uri, timeout));
    }

    private static RasterReader open(TiffSource file) throws IOException {
        try {
            return new RasterReader(file, TiffDirectory.read(file));
        } catch (IOException | RuntimeException | Error failure) {
            try {
                file.close();
            } catch (IOException closeFailure) {
                failure.addSuppressed(closeFailure);
            }
            throw failure;
        }
    }

    public RasterMetadata metadata() {
        return images.main().metadata();
    }

    /** Reads a window from the first band of a Float32 raster, in row-major order. */
    public float[] readFloat(int column, int row, int width, int height) throws IOException {
        if (metadata().sampleType() != SampleType.Float32) {
            throw new IllegalArgumentException("readFloat requires Float32 samples");
        }
        return readBand(0, column, row, width, height).floats();
    }

    /** Reads raw values from one zero-based band in a nonempty, in-bounds window. */
    public RasterSamples readBand(int band, int column, int row, int width, int height) throws IOException {
        return readBand(images.main(), band, column, row, width, height);
    }

    /**
     * Reads all bands in a nonempty, in-bounds window. Results are row-major,
     * with the original band order within each pixel. The window origin is zero-based.
     */
    public RasterSamples readBands(int column, int row, int width, int height) throws IOException {
        return readWindow(images.main(), 0, metadata().bandCount(), column, row, width, height);
    }

    /** Compatible internal overviews, largest first. Indices are zero-based. */
    public List<RasterMetadata> overviews() {
        return images.overviews().stream().map(TiffDirectory.Image::metadata).toList();
    }

    public RasterMetadata overviewMetadata(int index) {
        return overview(index).metadata();
    }

    public RasterSamples readOverview(int index, int column, int row, int width, int height) throws IOException {
        TiffDirectory.Image image = overview(index);
        return readWindow(image, 0, image.metadata().bandCount(), column, row, width, height);
    }

    public RasterSamples readOverviewBand(int index, int band, int column, int row, int width, int height)
            throws IOException {
        return readBand(overview(index), band, column, row, width, height);
    }

    private TiffDirectory.Image overview(int index) {
        if (index < 0 || index >= images.overviews().size()) {
            throw new IllegalArgumentException("Overview index outside the raster: " + index);
        }
        return images.overviews().get(index);
    }

    private RasterSamples readBand(TiffDirectory.Image image, int band, int column, int row, int width, int height)
            throws IOException {
        if (band < 0 || band >= image.metadata().bandCount()) {
            throw new IllegalArgumentException("Band index outside the raster: " + band);
        }
        return readWindow(image, band, 1, column, row, width, height);
    }

    private RasterSamples readWindow(TiffDirectory.Image image, int band, int bands,
            int column, int row, int width, int height) throws IOException {
        RasterMetadata metadata = image.metadata();
        long right = (long) column + width;
        long bottom = (long) row + height;
        long pixels = (long) width * height;
        if (column < 0 || row < 0 || width <= 0 || height <= 0
                || right > metadata.width() || bottom > metadata.height()) {
            throw new IllegalArgumentException("Window must be nonempty and inside the raster");
        }
        if (pixels > MAX_ARRAY_LENGTH / bands) {
            throw new IllegalArgumentException("Window contains too many samples for a Java array");
        }
        long fileSize = file.size();
        var window = new Window(column, row, (int) right, (int) bottom, band, bands);
        readBlocks(image, window, fileSize, null, null);
        var output = new RasterSamples(metadata.sampleType(), (int) pixels * bands);
        var compression = TiffCompression.fromTag(metadata.compression());
        try (var decoder = compression == TiffCompression.NONE ? null : new BlockDecoder(compression)) {
            readBlocks(image, window, fileSize, output, decoder);
        }
        file.size(); // Check for a source change reported during a concurrent read.
        return output;
    }

    private record Window(int column, int row, int right, int bottom, int band, int bands) {}

    private void readBlocks(TiffDirectory.Image image, Window window, long fileSize, RasterSamples output, BlockDecoder decoder)
            throws IOException {
        RasterMetadata metadata = image.metadata();
        var compression = TiffCompression.fromTag(metadata.compression());
        int predictor = metadata.predictor();
        boolean separate = metadata.planarConfiguration() == 2;
        int sourceBands = separate ? 1 : metadata.bandCount();
        int sampleBytes = metadata.sampleType().bytes();
        int blockWidth = metadata.blockWidth();
        int blockHeight = metadata.blockHeight();
        int across = 1 + (metadata.width() - 1) / blockWidth;
        long planeSize = (long) across * (1 + (metadata.height() - 1) / blockHeight);
        long rowSamples = (long) blockWidth * sourceBands;
        long rowBytes = rowSamples * sampleBytes;
        var buffer = output == null ? null : ByteBuffer.allocate(BUFFER_BYTES).order(metadata.byteOrder());
        int[] previous = output != null && predictor != 1 ? new int[sourceBands] : null;
        var tableValue = ByteBuffer.allocate(Long.BYTES).order(metadata.byteOrder());

        for (int plane = 0; plane < (separate ? window.bands : 1); plane++) {
            long planeOffset = separate ? (window.band + plane) * planeSize : 0;
            for (int blockRow = window.row / blockHeight; blockRow <= (window.bottom - 1) / blockHeight; blockRow++) {
                int top = blockRow * blockHeight;
                int storedRows = metadata.tiled() ? blockHeight : Math.min(blockHeight, metadata.height() - top);
                long expected = rowBytes * storedRows;
                for (int blockCol = window.column / blockWidth;
                        blockCol <= (window.right - 1) / blockWidth; blockCol++) {
                    int left = blockCol * blockWidth;
                    long index = planeOffset + (long) blockRow * across + blockCol;
                    long offset = image.offsets().unsigned(file, tableValue, index);
                    long bytes = image.byteCounts().unsigned(file, tableValue, index);
                    TiffDirectory.checkRange(fileSize, metadata.bigTiff(), offset, bytes, "raster block " + index);
                    validateByteCount(compression, bytes, expected, index);
                    if (output == null) continue;

                    int x = Math.max(left, window.column);
                    int y = Math.max(top, window.row);
                    int stride = (window.right - window.column) * window.bands;
                    var transfer = new Transfer(output, sourceBands, separate ? 0 : window.band,
                            separate ? 1 : window.bands, window.bands, rowSamples, x - left, y - top,
                            Math.min(window.right - left, blockWidth), Math.min(window.bottom - top, storedRows),
                            (y - window.row) * stride + (x - window.column) * window.bands + plane, stride);
                    if (compression == TiffCompression.NONE) {
                        readUncompressed(offset, buffer, transfer);
                    } else {
                        decoder.read(new TiffInput(file, offset, bytes), expected, index,
                                predictor, buffer, previous, transfer);
                    }
                }
            }
        }
    }

    private static void validateByteCount(TiffCompression compression, long bytes, long expected, long index)
            throws IOException {
        if (compression == TiffCompression.NONE && bytes != expected) {
            throw new IOException("Incorrect byte count for uncompressed TIFF block " + index);
        }
        // An LZW code emits at most 4096 bytes. A Zstd block emits at most
        // 128 KiB and requires at least four bytes for any nonempty output.
        int maxExpansion = switch (compression) {
            case LZW -> TiffLzwInputStream.TABLE_SIZE;
            case DEFLATE -> MAX_DEFLATE_EXPANSION;
            case ZSTD -> 32768;
            case NONE -> 1;
        };
        if (1 + (expected - 1) / maxExpansion > bytes) {
            throw new IOException(compression + " byte count cannot encode the expected size of TIFF block " + index);
        }
    }

    private void readUncompressed(long offset, ByteBuffer buffer, Transfer transfer) throws IOException {
        int sampleBytes = transfer.output.type().bytes();
        for (int row = transfer.top; row < transfer.bottom; row++) {
            long rowStart = row * transfer.rowSamples;
            long first = rowStart + (long) transfer.left * transfer.sourceBands + transfer.firstBand;
            long end = rowStart + (long) (transfer.right - 1) * transfer.sourceBands
                    + transfer.firstBand + transfer.bands;
            while (first < end) {
                int count = (int) Math.min(end - first, buffer.capacity() / sampleBytes);
                buffer.clear().limit(count * sampleBytes);
                file.readFully(offset + first * sampleBytes, buffer);
                transfer.copy(buffer, first, count);
                first += count;
            }
        }
    }

    private static void undoHorizontal(ByteBuffer data, long first, int count, long rowSamples,
            int[] previous, int sampleBytes) {
        long inRow = first % rowSamples;
        int band = (int) (inRow % previous.length);
        for (int j = 0; j < count; j++) {
            int at = j * sampleBytes;
            int base = inRow < previous.length ? 0 : previous[band];
            previous[band] = switch (sampleBytes) {
                case 1 -> {
                    byte sample = (byte) (data.get(at) + base);
                    data.put(at, sample);
                    yield sample;
                }
                case 2 -> {
                    short sample = (short) (data.getShort(at) + base);
                    data.putShort(at, sample);
                    yield sample;
                }
                case 4 -> {
                    int sample = data.getInt(at) + base;
                    data.putInt(at, sample);
                    yield sample;
                }
                default -> throw new AssertionError(sampleBytes);
            };
            if (++band == previous.length) band = 0;
            if (++inRow == rowSamples) inRow = 0;
        }
    }

    private record Transfer(RasterSamples output, int sourceBands, int firstBand, int bands, int pixelStride,
            long rowSamples, int left, int top, int right, int bottom, int destination, int stride) {
        void copy(ByteBuffer data, long first, int count) {
            long end = first + count;
            int sampleBytes = output.type().bytes();
            int firstRow = Math.max(top, (int) (first / rowSamples));
            int lastRow = Math.min(bottom - 1, (int) ((end - 1) / rowSamples));
            for (int row = firstRow; row <= lastRow; row++) {
                long rowStart = row * rowSamples;
                long windowStart = rowStart + (long) left * sourceBands;
                long from = Math.max(first, windowStart);
                long until = Math.min(end, rowStart + (long) right * sourceBands);
                if (from >= until) continue;
                int target = destination + (row - top) * stride;
                if (bands == sourceBands && sourceBands == pixelStride) {
                    output.copyFrom(data, (int) (from - first) * sampleBytes, target + (int) (from - windowStart),
                            (int) (until - from));
                    continue;
                }
                // The strided copy selects one source band per pixel or reads one separate plane.
                int band = (int) ((from - windowStart) % sourceBands);
                int skip = (firstBand - band + sourceBands) % sourceBands;
                if (skip >= until - from) continue;
                long sample = from + skip;
                target += (int) ((sample - windowStart) / sourceBands) * pixelStride;
                int limit = (int) (until - first) * sampleBytes;
                for (int byteIndex = (int) (sample - first) * sampleBytes; byteIndex < limit;
                        byteIndex += sourceBands * sampleBytes) {
                    long bits = switch (sampleBytes) {
                        case 1 -> data.get(byteIndex);
                        case 2 -> data.getShort(byteIndex);
                        case 4 -> data.getInt(byteIndex);
                        case 8 -> data.getLong(byteIndex);
                        default -> throw new AssertionError(sampleBytes);
                    };
                    output.putBits(target, bits);
                    target += pixelStride;
                }
            }
        }

        void copyFloating(byte[] data, long first, int count, int[] previous) {
            // Byte planes are ordered by significance. Differencing continues across planes
            // until the row ends. Assemble only selected samples in the caller's array.
            long rowBytes = rowSamples * output.type().bytes();
            int row = (int) (first / rowBytes);
            long inRow = first % rowBytes;
            for (int index = 0; index < count; row++, inRow = 0) {
                int stop = index + (int) Math.min(count - index, rowBytes - inRow);
                if (row < top || row >= bottom) {
                    index = stop;
                    continue;
                }
                int rowTarget = destination + (row - top) * stride;
                int band = (int) (inRow % sourceBands);
                int lane = (int) (inRow / rowSamples);
                long sample = inRow % rowSamples;
                for (; index < stop; index++) {
                    int base = inRow < sourceBands ? 0 : previous[band];
                    int value = Byte.toUnsignedInt((byte) (data[index] + base));
                    previous[band] = value;
                    long column = sample / sourceBands;
                    int selectedBand = band - firstBand;
                    if (column >= left && column < right && selectedBand >= 0 && selectedBand < bands) {
                        int target = rowTarget + (int) (column - left) * pixelStride + selectedBand;
                        long bits = lane == 0 ? 0 : output.floatingBits(target);
                        output.putBits(target, (bits << Byte.SIZE) | value);
                    }
                    inRow++;
                    if (++band == sourceBands) band = 0;
                    if (++sample == rowSamples) {
                        sample = 0;
                        lane++;
                    }
                }
            }
        }
    }

    private static final class DeflateInput extends InflaterInputStream {
        DeflateInput(InputStream input, Inflater inflater, byte[] scratch) {
            super(input, inflater, 1);
            inflater.reset();
            buf = scratch;
        }

        boolean finishedExactly() {
            return inf.finished() && inf.getRemaining() == 0;
        }
    }

    private static final class BlockDecoder implements AutoCloseable {
        private final TiffCompression compression;
        private final Inflater inflater;
        private final byte[] compressed;

        BlockDecoder(TiffCompression compression) {
            this.compression = compression;
            compressed = switch (compression) {
                case LZW -> new byte[8192];
                case DEFLATE -> new byte[BUFFER_BYTES];
                default -> null;
            };
            inflater = compression == TiffCompression.DEFLATE ? new Inflater() : null;
        }

        void read(TiffInput input, long expected, long index, int predictor,
                ByteBuffer buffer, int[] previous, Transfer transfer) throws IOException {
            try (InputStream decoder = switch (compression) {
                case LZW -> new TiffLzwInputStream(input, compressed);
                case DEFLATE -> new DeflateInput(input, inflater, compressed);
                case ZSTD -> new ZstdInputStream(new ZstdFrameInput(input, expected));
                default -> throw new AssertionError(compression);
            }) {
                int sampleBytes = transfer.output.type().bytes();
                for (long completed = 0; completed < expected;) {
                    int length = (int) Math.min(buffer.capacity(), expected - completed);
                    if (decoder.readNBytes(buffer.array(), 0, length) != length) {
                        throw new IOException("Truncated block or incorrect decoded size");
                    }
                    buffer.clear().limit(length);
                    long first = completed / sampleBytes;
                    int count = length / sampleBytes;
                    if (predictor == 3) {
                        transfer.copyFloating(buffer.array(), completed, length, previous);
                    } else {
                        if (predictor == 2) {
                            undoHorizontal(buffer, first, count, transfer.rowSamples, previous, sampleBytes);
                        }
                        transfer.copy(buffer, first, count);
                    }
                    completed += length;
                }
                if (decoder.read() != -1 || input.remaining() != 0
                        || (decoder instanceof DeflateInput deflate && !deflate.finishedExactly())) {
                    throw new IOException("Incorrect decoded size or trailing compressed data");
                }
            } catch (IOException | MalformedInputException e) {
                throw new IOException("Invalid " + compression + " TIFF block " + index + ": " + e.getMessage(), e);
            }
        }

        @Override
        public void close() {
            if (inflater != null) inflater.end();
        }
    }

    @Override
    public void close() throws IOException {
        file.close();
    }
}
