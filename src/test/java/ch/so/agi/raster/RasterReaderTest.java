package ch.so.agi.raster;

import static ch.so.agi.raster.ClassicTiffFixture.deflate;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.ClosedChannelException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class RasterReaderTest {
    @TempDir
    Path dir;

    @Test
    void readsUncompressedStripsWithAShortFinalStripAndRawNoData() throws IOException {
        var tiff = new ClassicTiffFixture(ByteOrder.LITTLE_ENDIAN, 3, 3);
        float nan = Float.intBitsToFloat(0x7fc00123);
        Path file = tiff.strips(2, tiff.floats(-1, 0, 1.5f, -9999, nan, -0.0f), tiff.floats(4, 5, 6))
                .ascii(42113, "-9999").write(dir.resolve("strips.tif"));
        try (var reader = RasterReader.open(file)) {
            RasterMetadata m = reader.metadata();
            assertEquals(3, m.width());
            assertEquals(3, m.height());
            assertEquals(1, m.bandCount());
            assertEquals("Float32", m.sampleType());
            assertEquals(ByteOrder.LITTLE_ENDIAN, m.byteOrder());
            assertEquals(1, m.compression());
            assertEquals(1, m.predictor());
            assertFalse(m.tiled());
            assertEquals(3, m.blockWidth());
            assertEquals(2, m.blockHeight());
            assertTrue(m.geoReference().isEmpty());
            assertTrue(m.horizontalEpsg().isEmpty());
            assertEquals(-9999, m.noData().orElseThrow());
            float[] full = reader.readFloat(0, 0, 3, 3);
            assertArrayEquals(new float[]{-1, 0, 1.5f, -9999, nan, -0.0f, 4, 5, 6}, full);
            assertEquals(0x7fc00123, Float.floatToRawIntBits(full[4]));
            assertArrayEquals(new float[]{nan, -0.0f, 5, 6}, reader.readFloat(1, 1, 2, 2));
            assertArrayEquals(new float[]{1.5f}, reader.readFloat(2, 0, 1, 1));
        }
    }

    @Test
    void readsBigEndianRectangularTilesAcrossBothAxesAndIgnoresPadding() throws IOException {
        int width = 19;
        int height = 36;
        var tiff = new ClassicTiffFixture(ByteOrder.BIG_ENDIAN, width, height);
        byte[][] blocks = new byte[4][];
        for (int block = 0; block < blocks.length; block++) {
            float[] tile = new float[16 * 32];
            for (int i = 0; i < tile.length; i++) {
                int x = block % 2 * 16 + i % 16;
                int y = block / 2 * 32 + i / 16;
                tile[i] = x < width && y < height ? 100 * y + x - 100 : -9999;
            }
            blocks[block] = deflate(tiff.floats(tile));
        }
        Path file = tiff.tiles(16, 32, blocks).shorts(259, 8).ascii(42113, "nan")
                .write(dir.resolve("tiles.tif"));
        try (var reader = RasterReader.open(file)) {
            RasterMetadata m = reader.metadata();
            assertEquals(ByteOrder.BIG_ENDIAN, m.byteOrder());
            assertEquals(8, m.compression());
            assertTrue(m.tiled());
            assertEquals(16, m.blockWidth());
            assertEquals(32, m.blockHeight());
            assertTrue(Double.isNaN(m.noData().orElseThrow()));
            assertArrayEquals(new float[]{2915, 2916, 2917, 3015, 3016, 3017, 3115, 3116, 3117},
                    reader.readFloat(15, 30, 3, 3));
            assertArrayEquals(new float[]{3418}, reader.readFloat(18, 35, 1, 1));
        }
    }

    @Test
    void readsAcrossCompressedInputAndOutputBufferBoundaries() throws IOException {
        int width = 173;
        int height = 151;
        var tiff = new ClassicTiffFixture(ByteOrder.LITTLE_ENDIAN, width, height);
        float[] samples = new float[width * height];
        var random = new Random(3);
        for (int i = 0; i < samples.length; i++) {
            samples[i] = random.nextFloat();
        }
        Path file = tiff.strips(height, deflate(tiff.floats(samples))).shorts(259, 32946)
                .write(dir.resolve("legacy-deflate.tif"));
        try (var reader = RasterReader.open(file)) {
            assertEquals(32946, reader.metadata().compression());
            assertTrue(reader.metadata().noData().isEmpty());
            assertArrayEquals(samples, reader.readFloat(0, 0, width, height));
            assertArrayEquals(new float[]{samples[94 * width + 125], samples[94 * width + 126],
                    samples[95 * width + 125], samples[95 * width + 126]}, reader.readFloat(125, 94, 2, 2));
        }
    }

    @Test
    void readsUncompressedTileRowsWiderThanTheTransferBuffer() throws IOException {
        int tileWidth = 16_400;
        var tiff = new ClassicTiffFixture(ByteOrder.BIG_ENDIAN, tileWidth + 1, 1);
        float[] firstTile = new float[tileWidth * 16];
        for (int i = 0; i < tileWidth; i++) {
            firstTile[i] = i;
        }
        float[] secondTile = new float[firstTile.length];
        secondTile[0] = -2;
        Path file = tiff.tiles(tileWidth, 16, tiff.floats(firstTile), tiff.floats(secondTile))
                .write(dir.resolve("wide-tile.tif"));
        try (var reader = RasterReader.open(file)) {
            float[] expected = Arrays.copyOf(firstTile, tileWidth + 1);
            expected[tileWidth] = -2;
            assertArrayEquals(expected, reader.readFloat(0, 0, tileWidth + 1, 1));
        }
    }

    @Test
    void readsDefaultsAndTwoInlineShortBlockCounts() throws IOException {
        Path defaults = pixel().remove(278).shorts(279, 4).write(dir.resolve("default.tif"));
        try (var reader = RasterReader.open(defaults)) {
            assertArrayEquals(new float[]{-2.5f}, reader.readFloat(0, 0, 1, 1));
        }
        var strips = new ClassicTiffFixture(ByteOrder.BIG_ENDIAN, 1, 2);
        Path shortCounts = strips.strips(1, strips.floats(2), strips.floats(3)).shorts(279, 4, 4)
                .write(dir.resolve("short-counts.tif"));
        try (var reader = RasterReader.open(shortCounts)) {
            assertArrayEquals(new float[]{2, 3}, reader.readFloat(0, 0, 1, 2));
        }
    }

    @Test
    void preservesExplicitUnknownCrsAndNonzeroTiepoint() throws IOException {
        var tiff = new ClassicTiffFixture(ByteOrder.BIG_ENDIAN, 3, 2);
        Path file = tiff.strips(2, tiff.floats(0, 1, 2, 3, 4, 5))
                .doubles(33550, 2, 3, 0)
                .doubles(33922, 4, 5, 0, 608, 885, 0, 0, 0, 0, 600, 900, 0)
                .shorts(34735, 1, 1, 1, 5, 1024, 0, 1, 1, 1025, 0, 1, 1, 2048, 0, 1, 4150,
                        3072, 34735, 1, 24, 4096, 0, 1, 5729, 32000)
                .write(dir.resolve("unknown-epsg.tif"));
        try (var reader = RasterReader.open(file)) {
            var m = reader.metadata();
            assertEquals(Map.of(1024, 1, 1025, 1, 2048, 4150, 3072, 32000, 4096, 5729), m.geoKeys());
            assertEquals(32000, m.horizontalEpsg().orElseThrow());
            assertEquals(new RasterMetadata.GeoReference(600, 900, 606, 894, 2, -3),
                    m.geoReference().orElseThrow());
        }
    }

    @Test
    void supportsGeoreferencingWithoutCrsAndDoesNotInferBaseCrsForProjection() throws IOException {
        var tiff = pixel().doubles(33550, 2, 3, 0).doubles(33922, 0, 0, 0, 600, 900, 0);
        Path file = tiff.write(dir.resolve("scale-only-crs-absent.tif"));
        try (var reader = RasterReader.open(file)) {
            assertTrue(reader.metadata().geoReference().isPresent());
            assertTrue(reader.metadata().horizontalEpsg().isEmpty());
        }
        tiff.shorts(34735, 1, 1, 0, 3, 1024, 0, 1, 1, 2048, 0, 1, 4326, 3072, 0, 1, 32767).write(file);
        try (var reader = RasterReader.open(file)) {
            assertTrue(reader.metadata().horizontalEpsg().isEmpty());
        }
        tiff.shorts(34735, 1, 1, 0, 2, 1024, 0, 1, 2, 2048, 0, 1, 4326).write(file);
        try (var reader = RasterReader.open(file)) {
            assertEquals(4326, reader.metadata().horizontalEpsg().orElseThrow());
        }
        tiff.shorts(34735, 1, 1, 1, 2, 1024, 0, 1, 0, 2048, 0, 1, 4978).write(file);
        try (var reader = RasterReader.open(file)) {
            assertEquals(4978, reader.metadata().geoKeys().get(2048));
            assertTrue(reader.metadata().horizontalEpsg().isEmpty());
        }
    }

    @Test
    void acceptsConsistentTiepointsRoundedNearZero() throws IOException {
        double modelX = 7 * 0.1;
        Path file = pixel().doubles(33550, 0.1, 1, 0)
                .doubles(33922, 7, 0, 0, modelX, 0, 0, 0, 0, 0, 0, 0, 0)
                .write(dir.resolve("rounded-tiepoints.tif"));
        try (var reader = RasterReader.open(file)) {
            assertEquals(0, reader.metadata().geoReference().orElseThrow().west(), Math.ulp(modelX));
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {254, 256, 258, 259, 262, 266, 274, 277, 278, 284, 317, 338, 339})
    void rejectsUnsupportedOrInvalidImageTags(int tag) throws IOException {
        int invalid = switch (tag) {
            case 256, 278, 284 -> 0;
            case 254 -> 1;
            case 258 -> 64;
            case 259 -> 5;
            case 262 -> 3;
            default -> 2;
        };
        reject(pixel().shorts(tag, invalid), "tag-" + tag);
    }

    @Test
    void rejectsMissingSampleFormatAndBadScalarTypesOrCounts() throws IOException {
        reject(pixel().remove(339), "sample-format-default");
        reject(pixel().longs(339, 3), "sample-format-type");
        reject(pixel().shorts(339, 3, 3), "sample-format-count");
        reject(pixel().longs(256, (int) 0x8000_0000L), "unsigned-width");
        reject(pixel().tag(258, 3, -1, new byte[4]), "unsigned-field-count");
        reject(pixel().tag(259, 5, 1, new byte[4]), "scalar-type");
    }

    @Test
    void rejectsInvalidDirectoriesAndWrongBlockTableCounts() throws IOException {
        Path file = dir.resolve("bad.tif");
        byte[] header = {'I', 'I', 42, 0, 8, 0, 0, 0};
        assertThrows(IOException.class, () -> RasterReader.open(Files.write(file, header)));
        header[0] = 'B';
        assertThrows(IOException.class, () -> RasterReader.open(Files.write(file, header)));
        header[0] = 'I';
        header[2] = 43;
        assertTrue(assertThrows(IOException.class, () -> RasterReader.open(Files.write(file, header)))
                .getMessage().contains("BigTIFF"));
        header[2] = 0;
        assertThrows(IOException.class, () -> RasterReader.open(Files.write(file, header)));
        header[2] = 42;
        header[7] = (byte) 0x80;
        assertThrows(IOException.class, () -> RasterReader.open(Files.write(file, header)));

        byte[] valid = Files.readAllBytes(pixel().write(file));
        assertThrows(IOException.class, () -> RasterReader.open(Files.write(file, Arrays.copyOf(valid, 20))));
        reject(pixel().longs(279, 4, 4), "too-many-strip-counts");
        reject(pixel().remove(273), "missing-offsets");
        reject(pixel().longs(324, 10).longs(325, 4), "mixed-layout");
        reject(new ClassicTiffFixture(ByteOrder.LITTLE_ENDIAN, 1, 1)
                .tiles(17, 16, new byte[4]), "invalid-tile-width");
        reject(new ClassicTiffFixture(ByteOrder.LITTLE_ENDIAN, 1, 1)
                .tiles(0x7fff_fff0, 0x7fff_fff0, new byte[4]), "block-overflow");
    }

    @Test
    void rejectsUnsupportedAndInconsistentGeoreferencing() throws IOException {
        reject(pixel().shorts(34735, 1, 1, 0, 1, 1025, 0, 1, 2), "point");
        reject(pixel().doubles(34264, 1), "matrix");
        reject(pixel().doubles(33920, 1), "legacy-matrix");
        reject(pixel().doubles(50844, 1), "rpc");
        reject(pixel().doubles(33550, 1, 1, 0), "partial-affine");
        reject(pixel().doubles(33922, 0, 0, 0, 100, 200, 0), "tiepoint-only");
        reject(pixel().doubles(33550, 1, -1, 0).doubles(33922, 0, 0, 0, 100, 200, 0), "south-up");
        reject(pixel().doubles(33550, 1, 1, 0).doubles(33922, 0, 0, 0, 100, 200, 0, 1, 1, 0, 102, 199, 0),
                "inconsistent-tiepoints");
        reject(pixel().doubles(33550, 1, 1, 0).doubles(33922, 0, 0, 0, Double.NaN, 200, 0), "invalid-origin");
        reject(pixel().shorts(34735, 1, 1, 0, 2, 1025, 0, 1, 1), "truncated-geokeys");
        reject(pixel().shorts(34735, 1, 1, 0, 1, 1026, 34737, 5, 0).ascii(34737, "x"), "invalid-ascii-reference");
        reject(pixel().shorts(34735, 1, 1, 0, 1, 1025, 34736, 1, 0).doubles(34736, 1), "geokey-type");
        reject(pixel().ascii(42113, "missing"), "invalid-nodata");
    }

    @Test
    void rejectsBadOffsetsByteCountsAndReadAfterFileTruncation() throws IOException {
        Path file = pixel().longs(279, 3).write(dir.resolve("incorrect-byte-count.tif"));
        try (var reader = RasterReader.open(file)) {
            assertThrows(IOException.class, () -> reader.readFloat(0, 0, 1, 1));
        }
        file = pixel().longs(279, -1).write(dir.resolve("unsigned-byte-count.tif"));
        try (var reader = RasterReader.open(file)) {
            assertThrows(IOException.class, () -> reader.readFloat(0, 0, 1, 1));
        }

        var tiff = new ClassicTiffFixture(ByteOrder.LITTLE_ENDIAN, 1, 1);
        file = tiff.longs(273, -1).longs(279, 4).write(dir.resolve("bad-offset.tif"));
        try (var reader = RasterReader.open(file)) {
            assertThrows(IOException.class, () -> reader.readFloat(0, 0, 1, 1));
        }
        Path truncated = pixel().write(dir.resolve("truncate.tif"));
        try (var reader = RasterReader.open(truncated);
                var writer = FileChannel.open(truncated, StandardOpenOption.WRITE)) {
            writer.truncate(writer.size() - 1);
            assertThrows(IOException.class, () -> reader.readFloat(0, 0, 1, 1));
        }
    }

    @Test
    void rejectsBrokenDeflateStreams() throws IOException {
        var fixture = new ClassicTiffFixture(ByteOrder.LITTLE_ENDIAN, 2, 1);
        byte[] correct = deflate(fixture.floats(1, 2));
        byte[] checksum = correct.clone();
        checksum[checksum.length - 1] ^= 1;
        byte[][] broken = {{0, 0}, Arrays.copyOf(correct, correct.length - 2), checksum,
                deflate(fixture.floats(1)), deflate(fixture.floats(1, 2, 3)),
                Arrays.copyOf(correct, correct.length + 1)};
        for (int i = 0; i < broken.length; i++) {
            Path file = fixture.strips(1, broken[i]).shorts(259, 8).write(dir.resolve("broken-" + i + ".tif"));
            try (var reader = RasterReader.open(file)) {
                assertTrue(assertThrows(IOException.class, () -> reader.readFloat(0, 0, 1, 1))
                        .getMessage().contains("DEFLATE"));
            }
        }
    }

    @Test
    void checksTheDeflateExpansionBoundWithoutRejectingHighlyCompressedData() throws IOException {
        var invalid = new ClassicTiffFixture(ByteOrder.LITTLE_ENDIAN, 8192, 8192);
        Path tooShort = invalid.strips(8192, deflate(invalid.floats(1))).shorts(259, 8)
                .write(dir.resolve("impossible-expansion.tif"));
        try (var reader = RasterReader.open(tooShort)) {
            assertTrue(assertThrows(IOException.class, () -> reader.readFloat(0, 0, 1, 1))
                    .getMessage().contains("DEFLATE byte count"));
        }

        var valid = new ClassicTiffFixture(ByteOrder.LITTLE_ENDIAN, 1024, 256);
        Path zeros = valid.strips(256, deflate(new byte[1024 * 256 * Float.BYTES])).shorts(259, 8)
                .write(dir.resolve("compressed-zeros.tif"));
        try (var reader = RasterReader.open(zeros)) {
            assertArrayEquals(new float[]{0}, reader.readFloat(1023, 255, 1, 1));
        }
    }

    @Test
    void smallWindowUsesOnlyItsBlockAtAnUnsignedSparseOffset() throws IOException {
        var fixture = new ClassicTiffFixture(ByteOrder.LITTLE_ENDIAN, 32, 16);
        byte[] good = deflate(fixture.floats(new float[16 * 16]));
        long offset = 0x8000_0010L;
        Path file = fixture.longs(322, 16).longs(323, 16).shorts(259, 8)
                .longs(324, (int) offset, (int) (offset + good.length)).longs(325, good.length, 2)
                .write(dir.resolve("sparse.tif"));
        try (var channel = FileChannel.open(file, StandardOpenOption.WRITE)) {
            var tail = ByteBuffer.allocate(good.length + 2).put(good).putShort((short) 0).flip();
            while (tail.hasRemaining()) {
                channel.write(tail, offset + tail.position());
            }
        }
        try (var reader = RasterReader.open(file)) {
            assertArrayEquals(new float[]{0}, reader.readFloat(3, 5, 1, 1));
            assertThrows(IOException.class, () -> reader.readFloat(16, 0, 1, 1));
            assertThrows(IOException.class, () -> reader.readFloat(15, 0, 2, 1));
        }
    }

    @Test
    void rejectsInvalidWindowsBeforeAllocationAndClosesTheReader() throws IOException {
        var huge = new ClassicTiffFixture(ByteOrder.LITTLE_ENDIAN, 100_000, 100_000);
        Path file = huge.longs(273, 120).longs(279, 1).shorts(259, 8).write(dir.resolve("huge-window.tif"));
        try (var reader = RasterReader.open(file)) {
            assertThrows(IllegalArgumentException.class, () -> reader.readFloat(0, 0, 100_000, 100_000));
            assertThrows(IllegalArgumentException.class, () -> reader.readFloat(1, 0, Integer.MAX_VALUE, 1));
            assertThrows(IllegalArgumentException.class, () -> reader.readFloat(0, 1, 1, Integer.MAX_VALUE));
            assertThrows(IllegalArgumentException.class, () -> reader.readFloat(-1, 0, 1, 1));
            assertThrows(IllegalArgumentException.class, () -> reader.readFloat(0, -1, 1, 1));
            assertThrows(IllegalArgumentException.class, () -> reader.readFloat(0, 0, 0, 1));
            assertThrows(IllegalArgumentException.class, () -> reader.readFloat(0, 0, 1, -1));
            assertThrows(IllegalArgumentException.class, () -> reader.readFloat(100_000, 0, 1, 1));
        }

        var reader = RasterReader.open(pixel().write(dir.resolve("closed.tif")));
        reader.close();
        reader.close();
        assertEquals(1, reader.metadata().width());
        assertThrows(ClosedChannelException.class, () -> reader.readFloat(0, 0, 1, 1));
        assertThrows(IOException.class, () -> RasterReader.open(dir.resolve("missing.tif")));
        assertThrows(IOException.class, () -> RasterReader.open(dir));
    }

    private ClassicTiffFixture pixel() {
        var fixture = new ClassicTiffFixture(ByteOrder.LITTLE_ENDIAN, 1, 1);
        return fixture.strips(1, fixture.floats(-2.5f));
    }

    private void reject(ClassicTiffFixture fixture, String name) throws IOException {
        Path file = fixture.write(dir.resolve(name + ".tif"));
        assertThrows(IOException.class, () -> RasterReader.open(file));
    }
}
