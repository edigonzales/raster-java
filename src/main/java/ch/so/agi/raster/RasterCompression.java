package ch.so.agi.raster;

import ch.so.agi.raster.RasterWriter.Options;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * A lossless encoding candidate. Estimates concern the main image, including
 * mask tiles and an allowance for block indexes. Headers and overviews are
 * excluded. Sampled bytes and fixed cost coefficients determine the order,
 * never elapsed time. Unrepresentative samples can give poor predictions.
 *
 * @param options usable writer settings
 * @param samples number of sampled tiles for these dimensions
 * @param estimatedBytes extrapolated payload and block table bytes
 * @param score comparative cost, lower is better
 */
public record RasterCompression(Options options, int samples, double estimatedBytes, double score) {
    /** Objective for ranking the same lossless encodings. */
    public enum Profile {
        /** Prioritize encoding and output throughput. */
        FAST,
        /** Minimize estimated main-image bytes. */
        SIZE,
        /** Balance estimated bytes, encoding and reading. */
        BALANCED,
        /** Prioritize sequential decoding and input throughput. */
        READ,
        /** Estimate transferred blocks and requests for 64-by-64 windows. Does not force COG layout. */
        CLOUD
    }

    private record Sample(RasterSamples tile, int width, int height) {}

    /** Selects a balanced lossless encoding for a dense TIFF.
     * @param source stable open source, owned by the caller
     * @return settings for {@link RasterWriter#write(java.nio.file.Path, RasterSource, Options)}
     * @throws IOException if a sample cannot be read or encoded
     * @throws IllegalArgumentException for an unsupported raster
     */
    public static Options select(RasterSource source) throws IOException {
        return select(source, Profile.BALANCED);
    }

    /** Selects settings for a dense TIFF with the specified objective.
     * @param source stable open source, owned by the caller
     * @param profile deterministic cost model
     * @return lossless writer settings
     * @throws IOException if a sample cannot be read or encoded
     * @throws IllegalArgumentException for an unsupported raster
     */
    public static Options select(RasterSource source, Profile profile) throws IOException {
        return compare(source, Options.DEFAULT, profile).getFirst().options;
    }

    /**
     * Ranks NONE, ZSTD 1–3, LZW and DEFLATE with compatible predictors.
     * Samples all tiles for grids of up to four tiles, otherwise three at fixed relative locations.
     * Square tiles grow from 64 to 128 to 256 until one tile covers the
     * raster. Only sizes up to one supported ZSTD window (8 MiB) are tested.
     * Holds these windows, one encoder and its output at a time. Calls are
     * independent. Keep the source open and unchanged through analysis and
     * writing. The caller retains ownership even when a read fails.
     * @param source open raster or computed view
     * @param layout supplies container, COG, overview, replacement and sparse
     *               policy. The encoding, predictor and tile dimensions are replaced.
     * @return immutable candidates in ascending cost order, best first
     * @throws IOException if a sample cannot be read or encoded
     * @throws IllegalArgumentException for an unsupported raster or layout
     */
    public static List<RasterCompression> compare(RasterSource source, Options layout) throws IOException {
        return compare(source, layout, Profile.BALANCED);
    }

    /**
     * Ranks the candidates of {@link #compare(RasterSource, Options)} using a fixed objective.
     * Changing the profile only changes scores and order. Scores are comparable within
     * one analysis. Use the first entry's options with the same unchanged source.
     * @param source open raster or computed view
     * @param layout output policy, with encoding and tile dimensions to be selected
     * @param profile objective, independent of container and COG settings
     * @return immutable ranked candidates
     * @throws IOException if a sample cannot be read or encoded
     * @throws IllegalArgumentException for an unsupported raster or layout
     */
    public static List<RasterCompression> compare(RasterSource source, Options layout, Profile profile) throws IOException {
        java.util.Objects.requireNonNull(profile);
        source.checkOpen();
        var data = source.metadata();
        var result = new ArrayList<RasterCompression>();
        int delta = data.sampleType().floatingPoint() ? 3 : 2;
        for (int side = 64; side <= 256; side *= 2) {
            if ((long) side * side * data.sampleType().bytes() * data.bandCount() > ZstdFrameInput.MAX_WINDOW) {
                if (!result.isEmpty()) break;
                throw new IllegalArgumentException("Use explicit compression for wide multispectral pixels");
            }
            var plain = settings(layout, side, TiffCompression.NONE, 1, 0);
            int raw = RasterWriter.validate(data, plain);
            var grid = TiffLayout.Shape.of(data.width(), data.height(), plain);
            int count = grid.tiles() <= 4 ? (int) grid.tiles() : 3;
            var samples = new ArrayList<Sample>(count);
            long masks = 0;
            for (int i = 0; i < count; i++) {
                RasterWriter.checkInterrupted();
                // Compare tile sizes over the same parts of the raster. Stagger
                // the columns to avoid sampling the same row or diagonal.
                int x = count == grid.tiles() ? i % grid.across() * side : anchor(grid.across(), side, (i + 1) % 3);
                int y = count == grid.tiles() ? i / grid.across() * side : anchor(grid.down(), side, i);
                int width = Math.min(side, data.width() - x);
                int height = Math.min(side, data.height() - y);
                var tile = source.readBands(x, y, width, height);
                if (tile.mask != null) masks += RasterWriter.packMask(tile.mask, width, height, plain).remaining();
                if (!plain.sparse() || !RasterWriter.implicit(tile, data)) {
                    samples.add(new Sample(tile, width, height));
                }
            }
            long table = (plain.container() == RasterWriter.Container.BIGTIFF ? 16L : 8L)
                    * (source.hasMask() ? 2 : 1);
            double factor = (double) grid.tiles() / count;
            for (TiffCompression codec : List.of(TiffCompression.NONE, TiffCompression.ZSTD,
                    TiffCompression.DEFLATE, TiffCompression.LZW)) {
                int[] levels = codec == TiffCompression.ZSTD ? new int[]{1, 2, 3} : new int[]{0};
                for (int level : levels) {
                    for (int predictor : new int[]{1, delta}) {
                        if (!codec.supports(predictor, data.sampleType())) continue;
                        RasterWriter.checkInterrupted();
                        var options = settings(layout, side, codec, predictor, level);
                        long bytes = encode(data, options, raw, samples);
                        double estimated = (bytes + masks) * factor + table * grid.tiles();
                        double work = samples.size() * factor * raw;
                        double score = score(profile, options, grid, estimated, work);
                        result.add(new RasterCompression(options, count, estimated, score));
                    }
                }
            }
            if (grid.tiles() == 1) break;
        }
        result.sort(Comparator.comparingDouble(RasterCompression::score));
        return List.copyOf(result);
    }

    private static double score(Profile profile, Options o, TiffLayout.Shape grid, double bytes, double raw) {
        double blocks = grid.tiles();
        return switch (profile) {
            case SIZE -> bytes;
            case FAST -> bytes + raw * writeCost(o) + blocks * 8192;
            case BALANCED -> bytes + raw * (writeCost(o) + readCost(o)) / 16 + blocks * 2048;
            case READ -> bytes + raw * readCost(o) * 2 + blocks * 4096;
            case CLOUD -> {
                // A 64-pixel span crosses a boundary at 63 possible starting offsets.
                double extra = 63.0 / o.tileWidth();
                double touched = (grid.across() == 1 ? 1 : 1 + extra) * (grid.down() == 1 ? 1 : 1 + extra);
                yield touched * (16_384 + (bytes + raw * readCost(o) / 16) / blocks);
            }
        };
    }

    private static int anchor(int blocks, int side, int third) {
        return (int) ((2L * third + 1) * blocks / 6) * side;
    }

    private static Options settings(Options layout, int side, TiffCompression codec, int predictor, int level) {
        return new Options(layout.container(), layout.cog(), codec, predictor, side, side, layout.overview(),
                layout.replaceExisting(), level, 0, layout.sparse());
    }

    private static long encode(RasterMetadata data, Options options, int raw, List<Sample> tiles)
            throws IOException {
        if (tiles.isEmpty()) return 0;
        if (options.compression() == TiffCompression.NONE) return (long) tiles.size() * raw;
        long bytes = 0;
        try (var encoder = new TiffBlockEncoder(data, options, raw)) {
            var buffer = ByteBuffer.allocate(Math.toIntExact(TiffBlockEncoder.maxLength(options, raw)));
            for (var sample : tiles) {
                bytes += encoder.encode(sample.tile, sample.width, sample.height, buffer).remaining();
            }
        }
        return bytes;
    }

    // Rounded cost classes from the separate R9.8.4 and R9.9.5 calibrations, in ns per raw byte.
    private static double writeCost(Options o) {
        return switch (o.compression()) {
            case NONE -> 0.03;
            case ZSTD -> switch (o.zstdLevel()) {
                case 1 -> 0.15;
                case 2 -> 0.25;
                default -> 1.1;
            };
            case DEFLATE -> 8;
            case LZW -> 4;
            case JPEG -> throw new AssertionError();
        } + (o.predictor() == 1 ? 0 : 0.7);
    }

    private static double readCost(Options o) {
        return switch (o.compression()) {
            case NONE -> 0.46;
            case ZSTD -> o.zstdLevel() == 3 ? 0.85 : 0.5;
            case DEFLATE -> 1.3;
            case LZW -> 2.3;
            case JPEG -> throw new AssertionError();
        } + (o.predictor() == 1 ? 0 : 0.75);
    }
}
