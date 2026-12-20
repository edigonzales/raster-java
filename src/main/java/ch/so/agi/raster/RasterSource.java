package ch.so.agi.raster;

import java.io.IOException;
import java.util.List;

/**
 * A reader or a lazy view of its pixels. Independent windows can be read
 * concurrently. The caller keeps the original readers open and their contents
 * stable until all reads and writes have completed.
 */
public abstract sealed class RasterSource permits RasterReader, RasterOperations.Result {
    RasterSource() {}

    abstract List<RasterReader> readers();

    /** {@return immutable full-resolution metadata, available even after close} */
    public abstract RasterMetadata metadata();

    /**
     * Reads raw samples (decoded RGB for JPEG) including NoData, in row-major order with all bands
     * interleaved per pixel. Each window must fit in one array and available memory.
     * @param column zero-based first column from the left
     * @param row zero-based first row from the top
     * @param width positive column count
     * @param height positive row count
     * @return fresh caller-owned samples in original band order within each pixel
     * @throws IllegalArgumentException for an invalid, out-of-bounds or oversized window
     * @throws IOException for a closed or unreadable source or unrepresentable result
     */
    public abstract RasterSamples readBands(int column, int row, int width, int height) throws IOException;
}
