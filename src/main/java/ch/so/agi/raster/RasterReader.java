package ch.so.agi.raster;

import ch.so.agi.raster.RasterGrid.Window;
import io.airlift.compress.MalformedInputException;
import io.airlift.compress.zstd.ZstdInputStream;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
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
public final class RasterReader extends RasterSource implements AutoCloseable {
    /**
     * Original TIFF layout of one image directory.
     * @param byteOrder byte order of the file
     * @param bigTiff true for a BigTIFF container
     * @param compression original tag, including both DEFLATE variants
     * @param predictor TIFF predictor (1, 2 or 3)
     * @param planarConfiguration 1 for interleaved samples, 2 for separate planes
     * @param tiled true for tiles, false for strips
     * @param blockWidth nominal tile or strip width in pixels
     * @param blockHeight nominal tile or strip height in pixels
     */
    public record Storage(ByteOrder byteOrder, boolean bigTiff, int compression, int predictor,
            int planarConfiguration, boolean tiled, int blockWidth, int blockHeight) {}

    private static final int BUFFER_BYTES = 64 * 1024;
    // RFC 1951: a match produces at most 258 bytes from at least two bits.
    private static final int MAX_DEFLATE_EXPANSION = 258 * Byte.SIZE / 2;

    private final TiffSource file;
    private final TiffDirectory.Images images;

    private RasterReader(TiffSource file, TiffDirectory.Images images) {
        this.file = file;
        this.images = images;
    }

    /**
     * Opens a local TIFF or BigTIFF. Keep the file unchanged until close.
     * @param path regular file
     * @return an open reader owned by the caller
     * @throws IOException if the source cannot be opened or its TIFF structure is invalid or unsupported
     */
    public static RasterReader open(Path path) throws IOException {
        path = path.toAbsolutePath();
        var attributes = Files.readAttributes(path, BasicFileAttributes.class);
        if (!attributes.isRegularFile()) {
            throw new IOException("Not a regular TIFF file: " + path);
        }
        return open(new LocalTiffSource(FileChannel.open(path, StandardOpenOption.READ),
                path, attributes.fileKey()));
    }

    @Override
    RasterReader reader() {
        return this;
    }

    void checkOpen() throws IOException {
        file.size();
    }

    LocalTiffSource.Identity localSource() {
        return file instanceof LocalTiffSource local ? local.identity() : null;
    }

    /**
     * Opens an HTTP(S) TIFF with a 15 second deadline per request attempt.
     * @param uri public HTTP(S) URL without credentials or fragment
     * @return an open reader owned by the caller
     * @throws IllegalArgumentException for an invalid URL
     * @throws IOException if the source cannot be opened or its TIFF structure is invalid or unsupported
     */
    public static RasterReader open(URI uri) throws IOException {
        return open(uri, Duration.ofSeconds(15));
    }

    /**
     * Requires unencoded byte ranges and rejects redirects. Callers accepting
     * untrusted URLs must restrict destinations before opening a reader.
     * @param uri public HTTP(S) URL without credentials or fragment
     * @param timeout positive deadline per range request attempt, at most one day
     * @return an open reader owned by the caller
     * @throws IllegalArgumentException for an invalid URL or timeout
     * @throws IOException if the source cannot be opened or its TIFF structure is invalid or unsupported
     */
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

    /** {@return physical storage of the full-resolution image} */
    public Storage storage() {
        return images.main().storage();
    }

    /**
     * {@return physical storage of this overview}
     * @param index zero-based index in {@link #overviews()}
     * @throws IllegalArgumentException for an unknown index
     */
    public Storage overviewStorage(int index) {
        return overview(index).storage();
    }

    @Override
    public RasterMetadata metadata() {
        return images.main().metadata();
    }

    /**
     * Reads raw Float32 values from band zero.
     * @param column zero-based first column
     * @param row zero-based first row
     * @param width positive column count
     * @param height positive row count
     * @return a fresh row-major array, including NoData
     * @throws IllegalArgumentException for other types or an invalid or oversized window
     * @throws IOException for unreadable data, source changes detected over HTTP or a closed reader
     */
    public float[] readFloat(int column, int row, int width, int height) throws IOException {
        if (metadata().sampleType() != SampleType.Float32) {
            throw new IllegalArgumentException("readFloat requires Float32 samples");
        }
        return readBand(0, column, row, width, height).floats();
    }

    /**
     * Reads a single full-resolution band.
     * @param band zero-based band index
     * @param column zero-based first column
     * @param row zero-based first row
     * @param width positive column count
     * @param height positive row count
     * @return fresh row-major raw samples, including NoData
     * @throws IllegalArgumentException for an invalid band or invalid or oversized window
     * @throws IOException for unreadable data, source changes detected over HTTP or a closed reader
     */
    public RasterSamples readBand(int band, int column, int row, int width, int height) throws IOException {
        return readBand(images.main(), band, column, row, width, height);
    }

    @Override
    public RasterSamples readBands(int column, int row, int width, int height) throws IOException {
        return readBands(column, row, width, height, null);
    }

    RasterSamples readBands(int column, int row, int width, int height, SharedBlocks cache) throws IOException {
        return readWindow(images.main(), 0, metadata().bandCount(), column, row, width, height, cache);
    }

    /** {@return immutable list of compatible internal overview descriptions, largest first} */
    public List<RasterMetadata> overviews() {
        return images.overviews().stream().map(TiffDirectory.Image::metadata).toList();
    }

    /**
     * {@return metadata of the selected overview}
     * @param index zero-based index in {@link #overviews()}
     * @throws IllegalArgumentException for an unknown index
     */
    public RasterMetadata overviewMetadata(int index) {
        return overview(index).metadata();
    }

    /**
     * Reads all bands in pixel coordinates of the selected overview.
     * @param index zero-based index in {@link #overviews()}
     * @param column zero-based first column
     * @param row zero-based first row
     * @param width positive column count
     * @param height positive row count
     * @return fresh raw samples including NoData, in row-major order with bands interleaved per pixel
     * @throws IllegalArgumentException for an invalid index or invalid or oversized window
     * @throws IOException for unreadable data, source changes detected over HTTP or a closed reader
     */
    public RasterSamples readOverview(int index, int column, int row, int width, int height) throws IOException {
        TiffDirectory.Image image = overview(index);
        return readWindow(image, 0, image.metadata().bandCount(), column, row, width, height, null);
    }

    /**
     * Reads one band in pixel coordinates of the selected overview.
     * @param index zero-based index in {@link #overviews()}
     * @param band zero-based band index
     * @param column zero-based first column
     * @param row zero-based first row
     * @param width positive column count
     * @param height positive row count
     * @return fresh raw samples including NoData, in row-major order
     * @throws IllegalArgumentException for an invalid index or invalid or oversized window
     * @throws IOException for unreadable data, source changes detected over HTTP or a closed reader
     */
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
        return readWindow(image, band, 1, column, row, width, height, null);
    }

    private RasterSamples readWindow(TiffDirectory.Image image, int band, int bands,
            int column, int row, int width, int height, SharedBlocks cache) throws IOException {
        RasterMetadata metadata = image.metadata();
        var window = new Window(column, row, width, height);
        window.checkInside(metadata.width(), metadata.height());
        int count = window.sampleCount(bands);
        long fileSize = file.size();
        readBlocks(image, window, band, bands, fileSize, null, null);
        var output = new RasterSamples(metadata.sampleType(), count);
        var compression = TiffCompression.fromTag(image.storage().compression());
        try (var decoder = compression == TiffCompression.NONE ? null
                : new BlockDecoder(compression, cache, localSource())) {
            readBlocks(image, window, band, bands, fileSize, output, decoder);
        }
        file.size(); // Check for a source change reported during a concurrent read.
        return output;
    }

    private void readBlocks(TiffDirectory.Image image, Window window, int band, int bands,
            long fileSize, RasterSamples output, BlockDecoder decoder) throws IOException {
        RasterMetadata metadata = image.metadata();
        var storage = image.storage();
        var compression = TiffCompression.fromTag(storage.compression());
        int predictor = storage.predictor();
        boolean separate = storage.planarConfiguration() == 2;
        int sourceBands = separate ? 1 : metadata.bandCount();
        int sampleBytes = metadata.sampleType().bytes();
        int blockWidth = storage.blockWidth();
        int blockHeight = storage.blockHeight();
        int across = 1 + (metadata.width() - 1) / blockWidth;
        long planeSize = (long) across * (1 + (metadata.height() - 1) / blockHeight);
        long rowSamples = (long) blockWidth * sourceBands;
        long rowBytes = rowSamples * sampleBytes;
        var buffer = output == null ? null : ByteBuffer.allocate(BUFFER_BYTES).order(storage.byteOrder());
        int[] previous = output != null && predictor != 1 ? new int[sourceBands] : null;
        var tableValue = ByteBuffer.allocate(Long.BYTES).order(storage.byteOrder());

        for (int plane = 0; plane < (separate ? bands : 1); plane++) {
            long planeOffset = separate ? (band + plane) * planeSize : 0;
            for (int blockRow = window.row() / blockHeight; blockRow <= (window.bottom() - 1) / blockHeight; blockRow++) {
                int top = blockRow * blockHeight;
                int storedRows = storage.tiled() ? blockHeight : Math.min(blockHeight, metadata.height() - top);
                long expected = rowBytes * storedRows;
                for (int blockCol = window.column() / blockWidth;
                        blockCol <= (window.right() - 1) / blockWidth; blockCol++) {
                    int left = blockCol * blockWidth;
                    long index = planeOffset + (long) blockRow * across + blockCol;
                    long offset = image.offsets().unsigned(file, tableValue, index);
                    long bytes = image.byteCounts().unsigned(file, tableValue, index);
                    TiffDirectory.checkRange(fileSize, storage.bigTiff(), offset, bytes, "raster block " + index);
                    validateByteCount(compression, bytes, expected, index);
                    if (output == null) continue;

                    int x = Math.max(left, window.column());
                    int y = Math.max(top, window.row());
                    int stride = window.width() * bands;
                    var transfer = new Transfer(output, sourceBands, separate ? 0 : band,
                            separate ? 1 : bands, bands, rowSamples, x - left, y - top,
                            Math.min(window.right() - left, blockWidth), Math.min(window.bottom() - top, storedRows),
                            (y - window.row()) * stride + (x - window.column()) * bands + plane, stride);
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

    // Only horizontal neighbours in the same local mosaic share these blocks.
    // A prime slot count avoids mapping power-of-two row strides to one slot.
    static final class SharedBlocks {
        private static final class Slot {
            LocalTiffSource.Identity file;
            long index;
            ByteBuffer data;
        }

        private final Slot[] slots = new Slot[17];

        SharedBlocks() {
            for (int i = 0; i < slots.length; i++) slots[i] = new Slot();
        }

        private Slot slot(LocalTiffSource.Identity file, long index) {
            return slots[Math.floorMod(index + file.hashCode(), slots.length)];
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
        private final TiffLzwInputStream lzw;
        private final byte[] compressed;

        private final SharedBlocks cache;
        private final LocalTiffSource.Identity file;

        BlockDecoder(TiffCompression compression, SharedBlocks cache, LocalTiffSource.Identity file) {
            this.cache = file == null ? null : cache;
            this.file = file;
            this.compression = compression;
            lzw = compression == TiffCompression.LZW ? new TiffLzwInputStream() : null;
            compressed = compression == TiffCompression.DEFLATE ? new byte[BUFFER_BYTES] : null;
            inflater = compression == TiffCompression.DEFLATE ? new Inflater() : null;
        }

        void read(TiffInput input, long expected, long index, int predictor,
                ByteBuffer buffer, int[] previous, Transfer transfer) throws IOException {
            // A full-width block will not be needed by the next tile in this row.
            if (cache == null || expected > BUFFER_BYTES
                    || (transfer.left == 0 && (long) transfer.right * transfer.sourceBands == transfer.rowSamples)) {
                decode(input, expected, index, predictor, buffer, previous, transfer);
                return;
            }
            var slot = cache.slot(file, index);
            synchronized (slot) {
                if (index != slot.index || !file.equals(slot.file)) {
                    slot.file = null; // A failed decode must not leave a usable entry.
                    if (slot.data == null) slot.data = ByteBuffer.allocate(BUFFER_BYTES);
                    decode(input, expected, index, predictor, slot.data.order(buffer.order()), previous, transfer);
                    slot.file = file;
                    slot.index = index;
                } else if (predictor == 3) {
                    // Floating prediction is reversed during transfer, integer prediction in the buffer.
                    transfer.copyFloating(slot.data.array(), 0, (int) expected, previous);
                } else {
                    transfer.copy(slot.data, 0, (int) expected / transfer.output.type().bytes());
                }
            }
        }

        private void decode(TiffInput input, long expected, long index, int predictor,
                ByteBuffer buffer, int[] previous, Transfer transfer) throws IOException {
            try (InputStream decoder = switch (compression) {
                case LZW -> lzw.resetBlock(input);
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

    /**
     * Releases the local channel or HTTP client. Finish all dependent operations first.
     * @throws IOException if closing the channel fails
     */
    @Override
    public void close() throws IOException {
        file.close();
    }
}
