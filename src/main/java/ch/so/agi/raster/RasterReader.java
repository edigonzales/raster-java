package ch.so.agi.raster;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.ClosedChannelException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/**
 * Reads the first image of a local, single-band Float32 Classic TIFF.
 * Close the reader when finished. An instance is intended for use by one thread.
 * Its immutable metadata remains available after close.
 */
public final class RasterReader implements AutoCloseable {
    private static final int BUFFER_BYTES = 64 * 1024;
    // RFC 1951: a match produces at most 258 bytes from at least two bits.
    private static final long MAX_DEFLATE_EXPANSION = 258L * Byte.SIZE / 2;

    private final FileChannel file;
    private final TiffDirectory.Image image;

    private RasterReader(FileChannel file, TiffDirectory.Image image) {
        this.file = file;
        this.image = image;
    }

    public static RasterReader open(Path path) throws IOException {
        if (!Files.readAttributes(path, BasicFileAttributes.class).isRegularFile()) {
            throw new IOException("Not a regular TIFF file: " + path);
        }
        FileChannel file = FileChannel.open(path, StandardOpenOption.READ);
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
        return image.metadata();
    }

    /**
     * Reads a nonempty, in-bounds window of raw Float32 samples in row-major order.
     * The zero-based column and row identify its upper-left pixel. The returned
     * array has width * height samples and belongs to the caller.
     *
     * @throws IllegalArgumentException if the window is invalid or cannot fit in a Java array
     * @throws IOException if the reader is closed or the requested data cannot be read
     */
    public float[] readFloat(int column, int row, int width, int height) throws IOException {
        RasterMetadata metadata = metadata();
        long right = (long) column + width;
        long bottom = (long) row + height;
        long samples = (long) width * height;
        if (column < 0 || row < 0 || width <= 0 || height <= 0
                || right > metadata.width() || bottom > metadata.height()) {
            throw new IllegalArgumentException("Window must be nonempty and inside the raster");
        }
        // Leave room for VM-specific array limits below the largest signed int.
        if (samples > Integer.MAX_VALUE - 8) {
            throw new IllegalArgumentException("Window contains too many samples for a Java array");
        }
        if (!file.isOpen()) {
            throw new ClosedChannelException();
        }
        long fileSize = file.size();
        var window = new Window(column, row, (int) right, (int) bottom);
        // Validate the requested block ranges and counts before allocating a potentially large result.
        readBlocks(window, fileSize, null);
        float[] result = new float[(int) samples];
        readBlocks(window, fileSize, result);
        return result;
    }

    private record Window(int column, int row, int right, int bottom) {}

    private void readBlocks(Window window, long fileSize, float[] result) throws IOException {
        RasterMetadata metadata = metadata();
        boolean readSamples = result != null;
        boolean deflate = metadata.compression() != 1;
        var buffer = readSamples ? ByteBuffer.allocate(BUFFER_BYTES).order(metadata.byteOrder()) : null;
        var tableValue = ByteBuffer.allocate(4).order(metadata.byteOrder());
        int blockWidth = metadata.blockWidth();
        int blockHeight = metadata.blockHeight();
        int across = 1 + (metadata.width() - 1) / blockWidth;
        int stride = window.right - window.column;
        Inflater inflater = readSamples && deflate ? new Inflater() : null;
        try {
            byte[] input = inflater == null ? null : new byte[BUFFER_BYTES];
            for (int blockRow = window.row / blockHeight; blockRow <= (window.bottom - 1) / blockHeight; blockRow++) {
                int top = blockRow * blockHeight;
                int storedRows = metadata.tiled() ? blockHeight : Math.min(blockHeight, metadata.height() - top);
                long expectedBytes = (long) blockWidth * storedRows * Float.BYTES;
                for (int blockCol = window.column / blockWidth;
                        blockCol <= (window.right - 1) / blockWidth; blockCol++) {
                    int left = blockCol * blockWidth;
                    long index = (long) blockRow * across + blockCol;
                    long offset = image.offsets().unsigned(file, tableValue, index);
                    long bytes = image.byteCounts().unsigned(file, tableValue, index);
                    TiffDirectory.checkRange(fileSize, offset, bytes, "raster block " + index);
                    if (!deflate && bytes != expectedBytes) {
                        throw new IOException("Incorrect byte count for uncompressed TIFF block " + index);
                    }
                    if (deflate && expectedBytes > bytes * MAX_DEFLATE_EXPANSION) {
                        throw new IOException("DEFLATE byte count cannot encode the expected size of TIFF block " + index);
                    }
                    if (!readSamples) {
                        continue;
                    }

                    int x = Math.max(left, window.column);
                    int y = Math.max(top, window.row);
                    var overlap = new Overlap(x - left, y - top,
                            Math.min(window.right - left, blockWidth), Math.min(window.bottom - top, storedRows),
                            (y - window.row) * stride + (x - window.column), stride);
                    if (inflater == null) {
                        readUncompressed(offset, blockWidth, overlap, buffer, result);
                    } else {
                        try {
                            readDeflate(offset, bytes, expectedBytes, inflater, input, buffer, blockWidth, overlap, result);
                        } catch (DataFormatException | IOException failure) {
                            throw new IOException("Invalid DEFLATE TIFF block " + index + ": " + failure.getMessage(),
                                    failure);
                        }
                        inflater.reset();
                    }
                }
            }
        } finally {
            if (inflater != null) {
                inflater.end();
            }
        }
    }

    private record Overlap(int left, int top, int right, int bottom, int destination, int stride) {}

    private void readUncompressed(long offset, int blockWidth, Overlap overlap, ByteBuffer buffer, float[] output)
            throws IOException {
        for (int row = overlap.top; row < overlap.bottom; row++) {
            int destination = overlap.destination + (row - overlap.top) * overlap.stride;
            for (int col = overlap.left; col < overlap.right;) {
                int count = Math.min(overlap.right - col, buffer.capacity() / Float.BYTES);
                buffer.clear().limit(count * Float.BYTES);
                long pixel = (long) row * blockWidth + col;
                TiffDirectory.readFully(file, offset + pixel * Float.BYTES, buffer);
                buffer.asFloatBuffer().get(output, destination + (col - overlap.left), count);
                col += count;
            }
        }
    }

    private void readDeflate(long offset, long bytes, long expected, Inflater inflater, byte[] input,
            ByteBuffer decoded, int blockWidth, Overlap overlap, float[] output) throws IOException, DataFormatException {
        ByteBuffer compressed = ByteBuffer.wrap(input);
        long remaining = bytes;
        long completed = 0;
        int used = 0;
        while (!inflater.finished()) {
            if (inflater.needsInput() && remaining != 0) {
                int count = (int) Math.min(remaining, input.length);
                compressed.clear().limit(count);
                TiffDirectory.readFully(file, offset + (bytes - remaining), compressed);
                inflater.setInput(input, 0, count);
                remaining -= count;
            }
            // Request at most one extra byte to distinguish an overlong block from its zlib trailer.
            int space = (int) Math.min(decoded.capacity() - used, expected - completed - used + 1);
            long consumed = inflater.getBytesRead();
            int produced = inflater.inflate(decoded.array(), used, space);
            used += produced;
            if (completed + used > expected) {
                throw new IOException("Decompressed data exceeds the expected block size");
            }
            if (used == decoded.capacity()) {
                copyDecoded(decoded, completed, used, blockWidth, overlap, output);
                completed += used;
                used = 0;
            }
            if (produced == 0 && !inflater.finished()
                    && (inflater.needsDictionary() || consumed == inflater.getBytesRead())) {
                throw new IOException("Truncated DEFLATE stream or decoder made no progress");
            }
        }
        if (completed + used != expected || remaining != 0 || inflater.getRemaining() != 0) {
            throw new IOException("Incorrect DEFLATE block size or trailing compressed data");
        }
        if (used != 0) {
            copyDecoded(decoded, completed, used, blockWidth, overlap, output);
        }
    }

    private static void copyDecoded(ByteBuffer decoded, long byteOffset, int bytes, int blockWidth,
            Overlap overlap, float[] output) {
        long first = byteOffset / Float.BYTES;
        long end = first + bytes / Float.BYTES;
        int firstRow = Math.max(overlap.top, (int) (first / blockWidth));
        int lastRow = Math.min(overlap.bottom - 1, (int) ((end - 1) / blockWidth));
        if (firstRow > lastRow) {
            return;
        }
        var samples = decoded.asFloatBuffer();
        for (int row = firstRow; row <= lastRow; row++) {
            long rowStart = (long) row * blockWidth;
            long left = Math.max(first, rowStart + overlap.left);
            long right = Math.min(end, rowStart + overlap.right);
            if (right > left) {
                int destination = overlap.destination + (row - overlap.top) * overlap.stride
                        + (int) (left - rowStart - overlap.left);
                samples.get((int) (left - first), output, destination, (int) (right - left));
            }
        }
    }

    @Override
    public void close() throws IOException {
        file.close();
    }
}
