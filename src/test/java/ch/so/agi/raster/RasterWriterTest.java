package ch.so.agi.raster;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ch.so.agi.crs.GeoKeys;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RasterWriterTest {
    @TempDir Path dir;

    private static final RasterMetadata.BandMetadata NO_BAND_METADATA = RasterMetadata.BandMetadata.EMPTY;

    private static RasterMetadata metadata(int width, int height, SampleType type, OptionalDouble noData,
            GeoKeys keys, List<RasterMetadata.BandMetadata> bands) {
        if (keys == GeoKeys.EMPTY) return RasterMetadata.numeric(width, height, type, noData, bands);
        return RasterMetadata.numeric(RasterGrid.of(width, height, 100, 200, 1, -1, keys), type, noData, bands);
    }

    private static GeoKeys projected() throws IOException {
        return GeoKeys.of(new short[]{1, 1, 0, 3, 1024, 0, 1, 1, 1025, 0, 1, 1, 3072, 0, 1, 2056},
                new double[0], "");
    }

    private static RasterWriter.Options options(boolean cog, RasterWriter.Overview overview, boolean replace) {
        return new RasterWriter.Options(RasterWriter.Container.AUTO, cog, TiffCompression.DEFLATE, 1,
                16, 16, overview, replace);
    }

    @Test
    void preservesUnitAndColorAndRejectsUnsupportedOverridesBeforeReplacement() throws IOException {
        Path path = dir.resolve("color.tif");
        for (String role : List.of("Blue", "Alpha", "Palette")) {
            var band = new RasterMetadata.BandMetadata(Optional.of("height"), OptionalDouble.of(2),
                    OptionalDouble.of(10), Optional.of("ft & m"), Optional.of(role));
            var metadata = metadata(1, 1, SampleType.UInt16, OptionalDouble.empty(), projected(), List.of(band));
            RasterWriter.Tiles tiles = (x, y, w, h) -> new RasterSamples(SampleType.UInt16, 1);
            var options = options(false, RasterWriter.Overview.NEAREST, true);
            if (role.equals("Blue")) RasterWriter.write(path, metadata, options, tiles);
            else assertThrows(IllegalArgumentException.class, () -> RasterWriter.write(path, metadata, options, tiles));
            try (var reader = RasterReader.open(path)) {
                var stored = reader.metadata().bands().getFirst();
                assertEquals("Blue", stored.colorInterpretation().orElseThrow());
                assertEquals("ft & m", stored.unit().orElseThrow());
            }
        }
    }

    @Test
    void preservesUnknownGeoKeysAndRawSamplesWithAComputedSource() throws IOException {
        var keys = GeoKeys.of(new short[]{1, 1, 1, 5, 1024, 0, 1, 1, 1025, 0, 1, 2, 5000, (short) 34735, 2, 24,
                5001, (short) 34736, 2, 0, 5002, (short) 34737, 4, 0, 7, (short) 65530},
                new double[]{0.125, Math.PI}, "new|");
        var name = new RasterMetadata.BandMetadata(Optional.of("Höhe: a < b &amp; \"c\"\r\ufeff"),
                OptionalDouble.of(2.5), OptionalDouble.of(-3));
        var metadata = metadata(17, 19, SampleType.Float64, OptionalDouble.of(-9999), keys, List.of(name));
        var path = dir.resolve("custom.tif");
        RasterWriter.write(path, metadata, new RasterWriter.Options(RasterWriter.Container.BIGTIFF, false,
                TiffCompression.ZSTD, 3, 16, 32, RasterWriter.Overview.NEAREST, false), (x, y, w, h) -> {
                    var samples = new RasterSamples(SampleType.Float64, w * h);
                    for (int row = 0; row < h; row++) {
                        for (int col = 0; col < w; col++) {
                            samples.doubles()[row * w + col] = (y + row) * 17 + (x + col) + 0x1p-28;
                        }
                    }
                    if (x == 0) {
                        samples.doubles()[0] = -0.0;
                        samples.doubles()[1] = Double.longBitsToDouble(0x7ff8000000001234L);
                    }
                    return samples;
                });
        try (var result = RasterReader.open(path)) {
            assertEquals(metadata.geoReference(), result.metadata().geoReference());
            assertEquals(metadata.bands(), result.metadata().bands());
            assertEquals(metadata.noData(), result.metadata().noData());
            assertTrue(result.storage().bigTiff());
            assertEquals(2, result.metadata().geoKeys().shortValue(1025).orElseThrow());
            assertArrayEquals(new int[]{7, 65530}, result.metadata().geoKeys().shorts(5000));
            assertArrayEquals(new double[]{0.125, Math.PI}, result.metadata().geoKeys().doubles(5001));
            assertEquals("new", result.metadata().geoKeys().text(5002).orElseThrow());
            var raw = result.readBands(0, 0, 2, 1).doubles();
            assertEquals(0x8000000000000000L, Double.doubleToRawLongBits(raw[0]));
            assertEquals(0x7ff8000000001234L, Double.doubleToRawLongBits(raw[1]));
            assertEquals(322 + 0x1p-28, result.readBands(16, 18, 1, 1).value(0));
        }
    }

    @Test
    void floatPredictorPreservesRawBitsAcrossRowsAndPartialTiles() throws IOException {
        int[] bits = {0x7fc01234, 0x80000000, 0x3fbadced, 0xff800000, 0x00000001, 0x7f800000, 0xffc0abcd};
        var metadata = RasterMetadata.numeric(19, 17, SampleType.Float32, OptionalDouble.empty(),
                List.of(NO_BAND_METADATA));
        var path = dir.resolve("float32.tif");
        var options = new RasterWriter.Options(RasterWriter.Container.AUTO, false, TiffCompression.ZSTD,
                3, 16, 16, RasterWriter.Overview.NEAREST, false);
        RasterWriter.write(path, metadata, options, (x, y, w, h) -> {
            var tile = new RasterSamples(SampleType.Float32, w * h);
            for (int i = 0; i < tile.size(); i++) {
                int pixel = (y + i / w) * 19 + x + i % w;
                tile.floats()[i] = Float.intBitsToFloat(bits[pixel % bits.length]);
            }
            return tile;
        });
        try (var reader = RasterReader.open(path)) {
            float[] values = reader.readBands(0, 0, 19, 17).floats();
            for (int i = 0; i < values.length; i++) {
                assertEquals(bits[i % bits.length], Float.floatToRawIntBits(values[i]));
            }
        }
    }

    @Test
    void completedTilesWaitForEarlierOutputWithoutHoldingTheEncoder() throws IOException {
        var file = dir.resolve("ordered.tif");
        var data = RasterMetadata.numeric(147, 16, SampleType.UInt32, OptionalDouble.empty(),
                List.of(NO_BAND_METADATA));
        for (var codec : List.of(TiffCompression.NONE, TiffCompression.DEFLATE)) {
            var options = new RasterWriter.Options(RasterWriter.Container.AUTO, false, codec, 1,
                    16, 16, RasterWriter.Overview.NEAREST, true);
            var third = new CountDownLatch(1);
            RasterWriter.write(file, data, options, (x, y, w, h, work) -> {
                if (x == 0) {
                    try {
                        assertTrue(third.await(10, TimeUnit.SECONDS));
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new InterruptedIOException();
                    }
                }
                if (x == 32) third.countDown();
                var samples = new RasterSamples(SampleType.UInt32, w * h);
                Arrays.fill(samples.ints(), ~x);
                return samples;
            }, List.of(), 2, null, false);
            try (var reader = RasterReader.open(file)) {
                int[] pixels = reader.readBands(0, 0, 147, 16).ints();
                for (int i = 0; i < pixels.length; i++) assertEquals(~(i % 147 / 16 * 16), pixels[i]);
            }
        }
    }

    @Test
    void parallelExportsPreserveReaderResultsEdgesAndOverviews() throws IOException {
        var file = dir.resolve("source.tif");
        var data = metadata(131, 73, SampleType.Float32, OptionalDouble.empty(), projected(),
                List.of(NO_BAND_METADATA));
        var input = new RasterWriter.Options(RasterWriter.Container.AUTO, false, TiffCompression.ZSTD,
                3, 32, 16, RasterWriter.Overview.NEAREST, false);
        RasterWriter.write(file, data, input, (x, y, w, h) -> {
            var samples = new RasterSamples(SampleType.Float32, w * h);
            for (int i = 0; i < samples.size(); i++) samples.floats()[i] = (y + i / w) * 131 + x + i % w;
            return samples;
        });
        try (var reader = RasterReader.open(file)) {
            var first = reader.readBands(0, 0, 16, 16).floats();
            var other = reader.readBands(16, 16, 16, 16).floats();
            var serial = dir.resolve("serial.tif");
            var parallel = dir.resolve("parallel.tif");
            for (var codec : List.of(TiffCompression.NONE, TiffCompression.LZW, TiffCompression.ZSTD)) {
                var options = new RasterWriter.Options(RasterWriter.Container.AUTO, true, codec,
                        codec == TiffCompression.NONE ? 1 : 3, 16, 16, RasterWriter.Overview.NEAREST, true);
                RasterWriter.write(serial, reader, options);
                RasterWriter.write(parallel, reader, options, 4);
                assertEquals(-1, Files.mismatch(serial, parallel));
                try (var result = RasterReader.open(parallel)) {
                    var pixels = result.readBands(0, 0, 131, 73).floats();
                    for (int i = 0; i < pixels.length; i++) assertEquals((float) i, pixels[i]);
                    assertEquals(72 * 131 + 130, result.readOverview(0, 65, 36, 1, 1).value(0));
                }
            }
            assertEquals(0, first[0]);
            assertEquals(16 * 131 + 16, other[0]);
        }
    }

    @Test
    void checksTileCompletenessSourceFailuresAndInterruptBeforePublishing() throws Exception {
        var path = dir.resolve("target.tif");
        var metadata = metadata(33, 17, SampleType.Float32, OptionalDouble.empty(), projected(),
                List.of(NO_BAND_METADATA));
        var options = options(true, RasterWriter.Overview.NEAREST, false);
        assertThrows(IOException.class, () -> RasterWriter.write(path, metadata, options, (x, y, w, h) -> null));
        assertThrows(IOException.class, () -> RasterWriter.write(path, metadata, options,
                (x, y, w, h) -> new RasterSamples(SampleType.Float64, w * h)));
        assertThrows(IOException.class, () -> RasterWriter.write(path, metadata, options,
                (x, y, w, h) -> new RasterSamples(SampleType.Float32, w * h - 1)));
        assertFalse(Files.exists(path));
        try (var files = Files.list(dir)) {
            assertEquals(List.of(), files.toList());
        }
        Files.writeString(path, "original");
        assertThrows(FileAlreadyExistsException.class, () -> RasterWriter.write(path, metadata, options,
                (x, y, w, h) -> { throw new AssertionError("existing target must fail before any source read"); }));
        var overwrite = options(true, RasterWriter.Overview.NEAREST, true);
        int[] calls = {0};
        assertThrows(IOException.class, () -> RasterWriter.write(path, metadata, overwrite,
                (x, y, w, h) -> {
                    if (++calls[0] > 6) throw new IOException("supplier stopped after first overview");
                    return new RasterSamples(SampleType.Float32, w * h);
                }));
        assertEquals("original", Files.readString(path));
        var task = new FutureTask<Void>(() -> {
            Thread.currentThread().interrupt();
            assertThrows(InterruptedIOException.class, () -> RasterWriter.write(path, metadata, overwrite,
                    (x, y, w, h) -> { throw new AssertionError("interrupted writer read a tile"); }));
            return null;
        });
        Thread.ofPlatform().start(task);
        task.get();
        assertEquals("original", Files.readString(path));
        try (var files = Files.list(dir)) {
            assertEquals(List.of(path), files.toList());
        }
    }

    @Test
    void rejectsActualSourcePathAndAliasesBeforeReplacement() throws IOException {
        var metadata = metadata(1, 1, SampleType.UInt8, OptionalDouble.empty(), GeoKeys.EMPTY, List.of(NO_BAND_METADATA));
        Path source = dir.resolve("source.tif");
        RasterWriter.write(source, metadata, RasterWriter.Options.DEFAULT,
                (x, y, w, h) -> new RasterSamples(SampleType.UInt8, 1));
        Path hard = Files.createLink(dir.resolve("hard.tif"), source);
        Path symbolic = Files.createSymbolicLink(dir.resolve("symbolic.tif"), source.getFileName());
        byte[] original = Files.readAllBytes(source);
        var overwrite = options(false, RasterWriter.Overview.NEAREST, true);
        try (var reader = RasterReader.open(source)) {
            for (Path alias : List.of(source, hard, symbolic)) {
                assertTrue(assertThrows(IOException.class, () -> RasterWriter.write(alias, reader, overwrite))
                        .getMessage().contains("same file"));
                assertArrayEquals(original, Files.readAllBytes(alias));
            }
            Path other = dir.resolve("other.tif");
            Files.writeString(other, "original");
            RasterWriter.write(other, reader, overwrite);
            try (var copied = RasterReader.open(other)) {
                assertEquals(0, copied.readBands(0, 0, 1, 1).value(0));
            }
        }
    }

    @Test
    void rejectsUnrepresentableMetadataAndAverageSentinelCollisions() throws IOException {
        var path = dir.resolve("bad.tif");
        var tooManyBands = metadata(1, 1, SampleType.UInt8, OptionalDouble.empty(), GeoKeys.EMPTY,
                Collections.nCopies(65536, NO_BAND_METADATA));
        assertThrows(IllegalArgumentException.class, () -> RasterWriter.write(path, tooManyBands,
                RasterWriter.Options.DEFAULT, (x, y, w, h) -> null));
        var unrepresentable = metadata(1, 1, SampleType.UInt8, OptionalDouble.of(300), GeoKeys.EMPTY,
                List.of(NO_BAND_METADATA));
        assertThrows(IOException.class, () -> RasterWriter.write(path, unrepresentable,
                RasterWriter.Options.DEFAULT, (x, y, w, h) -> null));

        var collision = metadata(17, 17, SampleType.UInt8, OptionalDouble.of(2), projected(),
                List.of(NO_BAND_METADATA));
        var average = options(true, RasterWriter.Overview.AVERAGE, false);
        assertTrue(assertThrows(IOException.class, () -> RasterWriter.write(path, collision, average,
                (x, y, w, h) -> {
                    var samples = new RasterSamples(SampleType.UInt8, w * h);
                    for (int i = 0; i < samples.size(); i++) samples.bytes()[i] = (byte) (i % 2 == 0 ? 1 : 3);
                    return samples;
                })).getMessage().contains("collides"));
        try (var files = Files.list(dir)) {
            assertEquals(List.of(), files.toList());
        }
    }

    @Test
    void averagesUnsignedValuesWithNearestEvenRoundingAndHandlesInvalidGroups() throws IOException {
        var metadata = metadata(17, 17, SampleType.UInt32, OptionalDouble.of(42), projected(),
                List.of(NO_BAND_METADATA));
        var path = dir.resolve("unsigned-average.tif");
        RasterWriter.write(path, metadata, options(true, RasterWriter.Overview.AVERAGE, false),
                (x, y, w, h) -> {
                    var samples = new RasterSamples(SampleType.UInt32, w * h);
                    for (int row = 0; row < h; row++) {
                        for (int col = 0; col < w; col++) {
                            int gx = x + col, gy = y + row;
                            samples.ints()[row * w + col] = gx < 2 && gy < 2 ? 42 : -2 + gx % 2;
                        }
                    }
                    return samples;
                });
        try (var reader = RasterReader.open(path)) {
            var lostAndTied = reader.readOverview(0, 0, 0, 2, 1);
            assertEquals(42, lostAndTied.value(0));
            assertEquals(4294967294d, lostAndTied.value(1));
            assertEquals(4294967294d, reader.readOverview(0, 8, 8, 1, 1).value(0));
        }
    }

    @Test
    void resolvesTheTargetParentThroughSymlinksBeforePublishing() throws IOException {
        Path physical = Files.createDirectory(dir.resolve("physical"));
        Path child = Files.createDirectory(physical.resolve("child"));
        Path link = Files.createSymbolicLink(dir.resolve("link"), child);
        Path other = Files.writeString(dir.resolve("output.tif"), "untouched");
        var metadata = metadata(1, 1, SampleType.UInt8, OptionalDouble.empty(), GeoKeys.EMPTY, List.of(NO_BAND_METADATA));
        RasterWriter.write(link.resolve("../output.tif"), metadata, options(false, RasterWriter.Overview.NEAREST, true),
                (x, y, w, h) -> {
                    var samples = new RasterSamples(SampleType.UInt8, 1);
                    samples.bytes()[0] = 37;
                    return samples;
                });
        assertEquals("untouched", Files.readString(other));
        try (var reader = RasterReader.open(physical.resolve("output.tif"))) {
            assertEquals(37, reader.readBands(0, 0, 1, 1).value(0));
        }
    }

    @Test
    void fastZstdReusesAnEncoderAcrossMixedBlocksAndEdgeTiles() throws IOException {
        int width = 512, height = 400;
        var metadata = RasterMetadata.numeric(width, height + 1, SampleType.UInt8, OptionalDouble.empty(),
                List.of(NO_BAND_METADATA));
        byte[] data = new byte[width * (height + 1)];
        new Random(17).nextBytes(data);
        // One full tile with raw, constant and many short matches, then a partial block.
        Arrays.fill(data, 65536, 131072, (byte) 42);
        for (int i = 131072; i < 196608; i++) data[i] &= 3;
        // Switch from varying offsets to runs with distance one inside the same frame.
        for (int i = 196608; i < width * height; i++) {
            if (i % 256 < 128) data[i] = 0;
            else if (i % 256 < 192) data[i] &= 7;
        }
        for (int level : new int[]{1, 2}) {
            var file = dir.resolve("mixed-" + level + ".tif");
            var options = new RasterWriter.Options(RasterWriter.Container.AUTO, false, TiffCompression.ZSTD,
                    1, width, height, RasterWriter.Overview.NEAREST, false, level);
            RasterWriter.write(file, metadata, options, (x, y, w, h) -> {
                var tile = new RasterSamples(SampleType.UInt8, w * h);
                System.arraycopy(data, y * width, tile.bytes(), 0, w * h);
                return tile;
            });
            try (var reader = RasterReader.open(file)) {
                assertEquals(50000, reader.storage().compression());
                assertArrayEquals(data, reader.readBands(0, 0, width, height + 1).bytes());
            }
        }
    }

    @Test
    void smallDeltasRepeatingAfterSeveralRowsStillUseMatches() throws IOException {
        int side = 256;
        var meta = RasterMetadata.numeric(side, side, SampleType.UInt8, OptionalDouble.empty(),
                List.of(NO_BAND_METADATA));
        var tile = new RasterSamples(SampleType.UInt8, side * side);
        byte[] bytes = tile.bytes();
        for (int rows : new int[]{5, 8, 16}) {
            var random = new Random(3123);
            int period = rows * side;
            for (int i = 0; i < bytes.length; i++) {
                bytes[i] = i < period ? (byte) (1 + random.nextInt(16)) : bytes[i - period];
            }
            for (int level : new int[]{1, 2}) {
                var path = dir.resolve("period-" + rows + "-" + level);
                var options = new RasterWriter.Options(RasterWriter.Container.AUTO, false, TiffCompression.ZSTD,
                        1, side, side, RasterWriter.Overview.NEAREST, false, level);
                RasterWriter.write(path, meta, options, (x, y, w, h) -> tile);
                assertTrue(Files.size(path) < 2L * period);
                try (var reader = RasterReader.open(path)) {
                    assertArrayEquals(bytes, reader.readBands(0, 0, side, side).bytes());
                }
            }
        }
    }

    @Test
    void huffmanReuseIsConfinedToTheCurrentFrame() throws IOException {
        int side = 512;
        var data = RasterMetadata.numeric(2 * side, side, SampleType.UInt8, OptionalDouble.empty(),
                List.of(NO_BAND_METADATA));
        var tile = new RasterSamples(SampleType.UInt8, side * side);
        var random = new Random(983);
        random.nextBytes(tile.bytes());
        for (int i = 0; i < tile.size(); i++) {
            if (i / 65536 != 2) tile.bytes()[i] = (byte) (random.nextInt(13) - 6);
        }
        for (int level : new int[]{1, 2}) {
            var output = dir.resolve("literals-" + level);
            var options = new RasterWriter.Options(RasterWriter.Container.AUTO, false, TiffCompression.ZSTD,
                    1, side, side, RasterWriter.Overview.NEAREST, false, level);
            RasterWriter.write(output, data, options, (x, y, w, h) -> tile);
            assertTrue(Files.size(output) < 2L * side * side * 3 / 4);
            try (var reader = RasterReader.open(output)) {
                for (int x : new int[]{side, 0}) {
                    assertArrayEquals(tile.bytes(), reader.readBands(x, 0, side, side).bytes());
                }
            }
        }
    }

    @Test
    void fastZstdFindsRepeatedDiagonalsInFloatingPointPlanes() throws IOException {
        var meta = RasterMetadata.numeric(513, 257, SampleType.Float64, OptionalDouble.empty(),
                List.of(NO_BAND_METADATA));
        RasterWriter.Tiles ramp = (x, y, w, h) -> {
            var tile = new RasterSamples(SampleType.Float64, w * h);
            for (int i = 0; i < w * h; i++) {
                int col = x + i % w, row = y + i / w;
                tile.doubles()[i] = col * .25 + 3 * row + Math.sin((col + row) * .01);
            }
            return tile;
        };
        for (int level : new int[]{1, 2}) {
            var path = dir.resolve("diagonal-" + level);
            var options = new RasterWriter.Options(RasterWriter.Container.AUTO, false, TiffCompression.ZSTD,
                    3, 256, 256, RasterWriter.Overview.NEAREST, false, level);
            RasterWriter.write(path, meta, options, ramp);
            assertTrue(Files.size(path) < 200_000, "Diagonal matches should compress the repeated rows");
            try (var reader = RasterReader.open(path)) {
                assertArrayEquals(ramp.read(0, 0, 513, 257).doubles(), reader.readBands(0, 0, 513, 257).doubles());
            }
        }
    }

    @Test
    void fastZstdKeepsPeriodicDataCompactAndHandlesDenseShortMatches() throws IOException {
        int side = 256;
        var metadata = RasterMetadata.numeric(side, side, SampleType.UInt8, OptionalDouble.empty(),
                List.of(NO_BAND_METADATA));
        var periodic = new RasterSamples(SampleType.UInt8, side * side);
        var dense = new RasterSamples(SampleType.UInt8, side * side);
        var noise = new Random(74);
        var stripe = new Random(356);
        for (int i = 0; i < side * side; i++) {
            // The distribution looks like predicted heights, but most of each row repeats.
            int x = i % side;
            periodic.bytes()[i] = (byte) (x < 128 ? 0 : x < 192 ? 1 : 65);
            // A fixed sample in the middle of the last 64-byte span sees only noise.
            if (x >= 224 && x < 232) periodic.bytes()[i] = (byte) stripe.nextInt(17, 119);
            // Four zeros and a changing byte produce over 8192 matches in one block.
            if (i % 5 == 4) dense.bytes()[i] = (byte) noise.nextInt(1, 256);
        }
        for (int level : new int[]{1, 2}) {
            var options = new RasterWriter.Options(RasterWriter.Container.AUTO, false, TiffCompression.ZSTD,
                    1, side, side, RasterWriter.Overview.NEAREST, false, level);
            for (var data : List.of(periodic, dense)) {
                var file = dir.resolve((data == periodic ? "periodic-" : "dense-") + level + ".tif");
                RasterWriter.write(file, metadata, options, (x, y, w, h) -> data);
                if (data == periodic) assertTrue(Files.size(file) < side * side / 8);
                try (var reader = RasterReader.open(file)) {
                    assertArrayEquals(data.bytes(), reader.readBands(0, 0, side, side).bytes());
                }
            }
        }
    }

    @Test
    void denseZstdFindsMatchesInRawBlocksAndChecksTheWholeFrame() throws IOException {
        int block = 128 * 1024;
        byte[] data = new byte[3 * block];
        new Random(994).nextBytes(data);
        System.arraycopy(data, 0, data, block, block);
        for (int i = 2 * block; i < data.length; i++) data[i] &= 7;
        byte[] encoded = new byte[(int) DenseZstdEncoder.maxLength(data.length)];
        int size = new DenseZstdEncoder(data.length).compress(data, encoded);
        assertTrue(size < 2 * block);
        var decoder = new ZstdDecoder();
        byte[] result = new byte[data.length];
        var input = new ZstdFrameInput(new java.io.ByteArrayInputStream(encoded, 0, size), data.length);
        decoder.reset(input, data.length);
        decoder.read(input, result, data.length, true);
        assertArrayEquals(data, result);
        encoded[size - 1] ^= 1;
        var damaged = new ZstdFrameInput(new java.io.ByteArrayInputStream(encoded, 0, size), data.length);
        decoder.reset(damaged, data.length);
        assertThrows(IOException.class, () -> decoder.read(damaged, result, data.length, true));
    }

    @Test
    void checksZstdLevelAgainstTheCodec() {
        assertEquals(3, new RasterWriter.Options(RasterWriter.Container.AUTO, false, TiffCompression.ZSTD,
                1, 16, 16, RasterWriter.Overview.NEAREST, false).zstdLevel());
        for (int level : new int[]{-1, 0, 4}) {
            assertThrows(IllegalArgumentException.class, () -> new RasterWriter.Options(RasterWriter.Container.AUTO,
                    false, TiffCompression.ZSTD, 1, 16, 16, RasterWriter.Overview.NEAREST, false, level));
        }
        assertThrows(IllegalArgumentException.class, () -> new RasterWriter.Options(RasterWriter.Container.AUTO,
                false, TiffCompression.LZW, 1, 16, 16, RasterWriter.Overview.NEAREST, false, 1));
    }

    @Test
    void writesZstdTilesLargerThanTheFrameWindowAndRejectsUnaddressableBuffers() throws IOException {
        var metadata = metadata(1, 1, SampleType.Float32, OptionalDouble.empty(), GeoKeys.EMPTY,
                List.of(NO_BAND_METADATA));
        var path = dir.resolve("large-tile.tif");
        var tooLarge = new RasterWriter.Options(RasterWriter.Container.AUTO, false, TiffCompression.ZSTD, 1,
                16400, 32736, RasterWriter.Overview.NEAREST, false);
        assertTrue(assertThrows(IllegalArgumentException.class, () -> RasterWriter.write(path, metadata, tooLarge,
                (x, y, w, h) -> null)).getMessage().contains("Compressed TIFF tile"));
        var large = new RasterWriter.Options(RasterWriter.Container.AUTO, false, TiffCompression.ZSTD, 1,
                1536, 1536, RasterWriter.Overview.NEAREST, false);
        RasterWriter.write(path, metadata, large, (x, y, w, h) -> {
            var samples = new RasterSamples(SampleType.Float32, 1);
            samples.floats()[0] = 7;
            return samples;
        });
        try (var reader = RasterReader.open(path)) {
            assertEquals(1536, reader.storage().blockWidth());
            assertEquals(7, reader.readFloat(0, 0, 1, 1)[0]);
        }
    }

    @Test
    void computesFloat64OverviewsAcrossCancellationAndOverflow() throws IOException {
        var metadata = metadata(17, 17, SampleType.Float64, OptionalDouble.empty(), projected(),
                List.of(NO_BAND_METADATA));
        var path = dir.resolve("extreme-average.tif");
        double max = Double.MAX_VALUE;
        RasterWriter.write(path, metadata, options(true, RasterWriter.Overview.AVERAGE, false),
                (x, y, w, h) -> {
                    var samples = new RasterSamples(SampleType.Float64, w * h);
                    if (x == 0 && y == 0) {
                        System.arraycopy(new double[]{0x1p90, 1, max, max, max, 4 * Double.MIN_VALUE},
                                0, samples.doubles(), 0, 6);
                        System.arraycopy(new double[]{-0x1p90, 1, max, max, -max, 0},
                                0, samples.doubles(), w, 6);
                    }
                    return samples;
                });
        try (var reader = RasterReader.open(path)) {
            assertArrayEquals(new double[]{0.5, max, Double.MIN_VALUE},
                    reader.readOverview(0, 0, 0, 3, 1).doubles());
        }
    }

    @Test
    void independentMaskNoDataAndSparseOverviews() throws Exception {
        var metadata = metadata(35, 33, SampleType.UInt16, OptionalDouble.of(99), projected(),
                List.of(NO_BAND_METADATA));
        var options = new RasterWriter.Options(RasterWriter.Container.BIGTIFF, true, TiffCompression.ZSTD,
                2, 16, 16, RasterWriter.Overview.AVERAGE, false).withSparse();
        Path file = dir.resolve("masked.tif");
        RasterWriter.Tiles values = (x,y,w,h) -> {
            var data = new RasterSamples(SampleType.UInt16, w * h);
            Arrays.fill(data.shorts(), (short) (x == 0 ? 99 : 7));
            if (x == 16 && y == 0) data.shorts()[0] = 123;
            return data;
        };
        RasterWriter.write(file, metadata, options, values, (x,y,w,h) -> {
            byte[] mask = new byte[w * h];
            Arrays.fill(mask, (byte) -1);
            if (x == 16 && y == 0) mask[0] = 0;
            return mask;
        });
        try (var r = RasterReader.open(file)) {
            assertTrue(r.hasMask());
            assertArrayEquals(new byte[]{-1, 0, -1}, r.readMask(15, 0, 3, 1));
            assertArrayEquals(new short[]{99, 123, 7}, r.readBands(15, 0, 3, 1).shorts());
            assertArrayEquals(new byte[]{0, -1}, r.readOverviewMask(0, 7, 0, 2, 1));
            assertEquals(7, r.readOverview(0, 8, 0, 1, 1).value(0));
            assertTrue(RasterOperations.sample(r, 0, 116.5, 199.5).isEmpty());
            var formula = RasterOperations.calc("isNoData(A)", java.util.Map.of("A", r));
            assertArrayEquals(new double[]{1, 1, 0}, formula.readBands(15, 0, 3, 1).doubles());
            var clip = RasterOperations.clip(r, new RasterGrid.Window(15, 0, 3, 1));
            assertArrayEquals(new byte[]{-1, 0, -1}, clip.readMask(0, 0, 3, 1));
            var catalog = ch.so.agi.crs.CrsCatalog.load();
            var grid = RasterGrid.of(17, 16, 100, 200, 2, -2, projected());
            for (var method : List.of(RasterOperations.Resampling.MAX, RasterOperations.Resampling.BILINEAR)) {
                var view = RasterOperations.align(r, grid, method, catalog);
                assertEquals(7, view.readBands(8, 0, 1, 1).value(0));
            }
        }
        var base = dir.resolve("base");
        RasterWriter.write(base, metadata, options, (x,y,w,h) -> new RasterSamples(SampleType.UInt16, w*h));
        try (var mosaic = RasterMosaic.open(List.of(base, file))) {
            assertArrayEquals(new short[]{0, 0, 7}, mosaic.readBands(15, 0, 3, 1).shorts());
            assertArrayEquals(new byte[]{-1, -1, -1}, mosaic.readMask(15, 0, 3, 1));
        }
        var bad = dir.resolve("bad");
        assertThrows(IOException.class, () -> RasterWriter.write(bad, metadata, options, values,
                (x,y,w,h) -> new byte[]{1}));
        assertFalse(Files.exists(bad));
    }

    @Test
    void sparseDoesNotDiscardNegativeZeroOrNanPayloads() throws Exception {
        var file = dir.resolve("zeros.tif");
        var data = RasterMetadata.numeric(513, 1, SampleType.Float32, OptionalDouble.empty(), List.of(NO_BAND_METADATA));
        RasterWriter.write(file, data, RasterWriter.Options.DEFAULT.withSparse(), (x,y,w,h) -> {
            var samples = new RasterSamples(SampleType.Float32, w);
            if (x == 0) samples.floats()[0] = -0f;
            if (x == 512) samples.floats()[0] = Float.intBitsToFloat(0x7fc00044);
            return samples;
        });
        try (var reader = RasterReader.open(file)) {
            float[] values = reader.readFloat(0, 0, 513, 1);
            assertEquals(-0f, values[0]);
            assertEquals(0f, values[256]);
            assertEquals(0x7fc00044, Float.floatToRawIntBits(values[512]));
        }
    }

    @Test
    void maskCannotRepresentOneMissingBand() throws Exception {
        var bands = List.of(NO_BAND_METADATA, NO_BAND_METADATA);
        var floating = metadata(35, 33, SampleType.Float32, OptionalDouble.empty(), projected(), bands);
        var path = dir.resolve("float.tif");
        RasterWriter.MaskTiles valid = (x, y, w, h) -> {
            var mask = new byte[w * h];
            Arrays.fill(mask, (byte) -1);
            return mask;
        };
        RasterWriter.write(path, floating, options(true, RasterWriter.Overview.AVERAGE, false), (x, y, w, h) -> {
            var data = new RasterSamples(SampleType.Float32, w * h * 2);
            for (int i = 0; i < data.size(); i += 2) {
                data.floats()[i] = Float.NaN;
                data.floats()[i + 1] = 7;
            }
            return data;
        }, valid);
        try (var reader = RasterReader.open(path)) {
            for (int i = 0; i < 2; i++) {
                assertArrayEquals(new float[]{Float.NaN, 7}, reader.readOverview(i, 0, 0, 1, 1).floats());
                assertEquals(-1, reader.readOverviewMask(i, 0, 0, 1, 1)[0]);
            }
            var raw = dir.resolve("raw.tif");
            RasterWriter.write(raw, floating, RasterWriter.Options.DEFAULT, reader::readBands);
            try (var copy = RasterReader.open(raw)) {
                assertFalse(copy.hasMask());
                assertArrayEquals(new float[]{Float.NaN, 7}, copy.readBands(0, 0, 1, 1).floats());
            }
        }
        var a = dir.resolve("a.tif");
        var b = dir.resolve("b.tif");
        RasterWriter.write(a, metadata(1, 1, SampleType.UInt8, OptionalDouble.empty(), projected(), bands),
                RasterWriter.Options.DEFAULT, (x, y, w, h) -> new RasterSamples(SampleType.UInt8, 2), valid);
        var grid = RasterGrid.of(1, 1, 101, 200, 1, -1, projected());
        RasterWriter.write(b, RasterMetadata.numeric(grid, SampleType.UInt8, OptionalDouble.of(99), bands),
                RasterWriter.Options.DEFAULT, (x, y, w, h) -> {
                    var data = new RasterSamples(SampleType.UInt8, 2);
                    data.bytes()[0] = 99;
                    data.bytes()[1] = 7;
                    return data;
                });
        var index = dir.resolve("bands.ridx");
        try (var mosaic = RasterMosaic.open(List.of(a, b))) {
            mosaic.writeIndex(index, false);
            assertThrows(IOException.class, () -> mosaic.readBands(1, 0, 1, 1));
        }
        try (var mosaic = RasterMosaic.open(index)) {
            assertThrows(IOException.class, () -> mosaic.readBands(1, 0, 1, 1));
        }
    }

    @Test
    void automaticCompressionRanksActualEdgeTilesAndPreservesOutputPolicy() throws Exception {
        var path = dir.resolve("edges.tif");
        var meta = metadata(32, 18, SampleType.UInt32, OptionalDouble.empty(), projected(), List.of(NO_BAND_METADATA));
        RasterWriter.write(path, meta, RasterWriter.Options.DEFAULT, (x, y, w, h) -> {
            var tile = new RasterSamples(SampleType.UInt32, w * h);
            for (int i = 0; i < tile.size(); i++) tile.ints()[i] = Integer.MIN_VALUE + i;
            return tile;
        });
        var layout = new RasterWriter.Options(RasterWriter.Container.BIGTIFF, true, TiffCompression.NONE,
                1, 16, 16, RasterWriter.Overview.AVERAGE, true).withSparse();
        var reader = RasterReader.open(path);
        try (reader) {
            var ranking = RasterCompression.compare(reader, layout);
            assertEquals(11, ranking.size());
            assertEquals(ranking, RasterCompression.compare(reader, layout));
            double prior = 0;
            for (var c : ranking) {
                var o = c.options();
                assertTrue(c.score() >= prior && Double.isFinite(c.score()));
                prior = c.score();
                assertEquals(1, c.samples());
                assertEquals(64, o.tileWidth());
                assertTrue(o.sparse() && o.cog() && o.replaceExisting());
                assertEquals(RasterWriter.Container.BIGTIFF, o.container());
                assertEquals(RasterWriter.Overview.AVERAGE, o.overview());
                assertTrue(o.compression() != TiffCompression.JPEG && o.predictor() != 3);
                Path output = dir.resolve("encoded.tif");
                RasterWriter.write(output, reader, o);
                try (var copy = RasterReader.open(output)) {
                    assertArrayEquals(reader.readBands(0, 0, 32, 18).ints(), copy.readBands(0, 0, 32, 18).ints());
                }
            }
            assertThrows(IOException.class, () -> RasterWriter.write(path, reader, ranking.getFirst().options()));
        }
        assertThrows(IOException.class, () -> RasterCompression.select(reader));
    }

    @Test
    void incompressiblePixelsAndConstantPixelsChooseDifferentLosslessEncodings() throws Exception {
        for (boolean noise : new boolean[]{true, false}) {
            var meta = RasterMetadata.numeric(256, 256, SampleType.UInt8, OptionalDouble.empty(), List.of(NO_BAND_METADATA));
            var file = dir.resolve("noise-" + noise);
            RasterWriter.write(file, meta, RasterWriter.Options.DEFAULT, (x, y, w, h) -> {
                var tile = new RasterSamples(SampleType.UInt8, w * h);
                if (noise) new Random(984).nextBytes(tile.bytes());
                return tile;
            });
            try (var reader = RasterReader.open(file)) {
                var ranked = RasterCompression.compare(reader, RasterWriter.Options.DEFAULT);
                assertEquals(33, ranked.size());
                assertEquals(RasterCompression.select(reader), ranked.getFirst().options());
                assertEquals(noise, ranked.getFirst().options().compression() == TiffCompression.NONE);
                assertTrue(ranked.stream().allMatch(c -> c.samples() <= 4 && c.samples() > 0));
            }
        }
    }

    @Test
    void profilesRankTheSameEncodingsWithoutChangingLayoutOrDefault() throws Exception {
        var file = dir.resolve("structured.tif");
        var data = metadata(269, 181, SampleType.Float32, OptionalDouble.empty(), projected(), List.of(NO_BAND_METADATA));
        RasterWriter.write(file, data, RasterWriter.Options.DEFAULT, (x, y, w, h) -> {
            var tile = new RasterSamples(SampleType.Float32, w * h);
            for (int i = 0; i < tile.size(); i++) tile.floats()[i] = 500 + (i % w + x) / 10f + (i / w + y) / 5f;
            return tile;
        });
        try (var r = RasterReader.open(file)) {
            var layout = RasterWriter.Options.DEFAULT;
            var balanced = RasterCompression.compare(r, layout);
            assertEquals(balanced, RasterCompression.compare(r, layout, RasterCompression.Profile.BALANCED));
            var choices = new java.util.HashSet<RasterWriter.Options>();
            for (var profile : RasterCompression.Profile.values()) {
                var ranking = RasterCompression.compare(r, layout, profile);
                assertEquals(balanced.size(), ranking.size());
                double prior = 0;
                for (var item : ranking) {
                    assertTrue(item.score() >= prior && Double.isFinite(item.score()));
                    prior = item.score();
                    var original = balanced.stream().filter(c -> c.options().equals(item.options())).findFirst().orElseThrow();
                    assertEquals(original.estimatedBytes(), item.estimatedBytes());
                    if (profile == RasterCompression.Profile.SIZE) assertEquals(item.estimatedBytes(), item.score());
                }
                var best = RasterCompression.select(r, profile);
                assertEquals(ranking.getFirst().options(), best);
                assertFalse(best.cog());
                choices.add(best);
            }
            assertTrue(choices.size() > 1);
        }
    }
}
