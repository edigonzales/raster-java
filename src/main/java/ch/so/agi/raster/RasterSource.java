package ch.so.agi.raster;

import java.io.IOException;
import java.util.List;

/**
 * A reader or a lazy view of its pixels. Independent windows can be read
 * concurrently. The caller keeps the original readers open and their contents
 * stable until all reads and writes have completed.
 */
public abstract sealed class RasterSource implements java.io.Closeable permits RasterReader, RasterMosaic, RasterOperations.Result {
    RasterSource() {}

    List<RasterSource> readers() { return List.of(this); }
    abstract List<LocalTiffSource.Identity> inputs();
    abstract void checkOpen() throws IOException;

    /** Reads one raw band into fresh storage.
     * @param band zero-based band
     * @param column left edge
     * @param row top edge
     * @param width window width
     * @param height window height
     * @return one band in row order
     * @throws IOException for source errors
     */
    public RasterSamples readBand(int band, int column, int row, int width, int height) throws IOException {
        int bands = metadata().bandCount();
        if (band < 0 || band >= bands) throw new IllegalArgumentException("Band index outside raster");
        var all = readBands(column, row, width, height);
        if (bands == 1) return all;
        var values = new RasterSamples(all.type(), all.size() / bands);
        for (int i = 0; i < values.size(); i++) all.copy(i * bands + band, values, i, 1);
        values.mask = all.mask;
        return values;
    }

    /** {@return whether an explicit pixel mask is present, independently of NoData} */
    public boolean hasMask() { return false; }

    /**
     * Reads explicit per-pixel validity in row order. Does not apply NoData or alpha.
     * @param column first column
     * @param row first row
     * @param width window width
     * @param height window height
     * @return fresh array with 0 for masked pixels, 255 otherwise
     * @throws IOException for closed or unreadable inputs
     */
    public byte[] readMask(int column, int row, int width, int height) throws IOException {
        checkOpen();
        var w = new RasterGrid.Window(column, row, width, height);
        w.checkInside(metadata().width(), metadata().height());
        if (hasMask()) return readBands(column, row, width, height).mask;
        return allValid(w);
    }

    static byte[] allValid(RasterGrid.Window window) {
        byte[] result = new byte[window.sampleCount(1)];
        java.util.Arrays.fill(result, (byte) 255);
        return result;
    }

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
