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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Random;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class RasterReaderTest {
    @TempDir
    Path dir;

    @Test
    void readsOnlyCompatibleReducedSubIfdsAndDetectsAnAncestorCycle() throws IOException {
        var main = new ClassicTiffFixture(ByteOrder.LITTLE_ENDIAN, 3, 3);
        main.strips(3, main.floats(1, 2, 3, 4, 5, 6, 7, 8, 9));
        var child = new ClassicTiffFixture(ByteOrder.LITTLE_ENDIAN, 2, 2);
        child.strips(2, child.floats(1, 3, 7, 9));
        try (var reader = RasterReader.open(main.writeWithSubIfd(dir.resolve("page.tif"), child))) {
            assertTrue(reader.overviews().isEmpty());
        }
        child.longs(254, 1).shorts(259, 7);
        try (var reader = RasterReader.open(main.writeWithSubIfd(dir.resolve("unsupported.tif"), child))) {
            assertTrue(reader.overviews().isEmpty());
        }
        child.remove(259);
        try (var reader = RasterReader.open(main.writeWithSubIfd(dir.resolve("overview.tif"), child))) {
            assertEquals(1, reader.overviews().size());
            assertArrayEquals(new float[]{1, 3, 7, 9}, reader.readOverview(0, 0, 0, 2, 2).floats());
            assertArrayEquals(new float[]{5}, reader.readFloat(1, 1, 1, 1));
        }
        child.longs(330, 8);
        Path cycle = main.writeWithSubIfd(dir.resolve("cyclic.tif"), child);
        assertTrue(assertThrows(IOException.class, () -> RasterReader.open(cycle))
                .getMessage().contains("Cyclic TIFF IFD reference"));
    }

    @Test
    void offersNestedOverviewsOnlyThroughACompatibleGridOrDirectMainLink() throws IOException {
        var main = new ClassicTiffFixture(ByteOrder.LITTLE_ENDIAN, 4, 4);
        main.strips(4, main.floats(new float[16])).doubles(33550, 1, 1, 0)
                .doubles(33922, 0, 0, 0, 100, 200, 0);
        var child = new ClassicTiffFixture(ByteOrder.LITTLE_ENDIAN, 2, 2);
        child.strips(2, child.floats(1, 2, 3, 4)).longs(254, 1)
                .doubles(33550, 2, 2, 0).doubles(33922, 0, 0, 0, 120, 200, 0);
        var grandchild = new ClassicTiffFixture(ByteOrder.LITTLE_ENDIAN, 1, 1);
        grandchild.strips(1, grandchild.floats(8)).longs(254, 1);
        Path path = main.writeWithSubIfd(dir.resolve("nested.tif"), child, grandchild);
        try (var reader = RasterReader.open(path)) {
            assertTrue(reader.overviews().isEmpty());
        }

        byte[] data = Files.readAllBytes(path);
        var bytes = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        int childOffset = subIfdOffset(bytes, 8);
        int directOffset = subIfdOffset(bytes, childOffset);
        bytes.putInt(8 + 2 + Short.toUnsignedInt(bytes.getShort(8)) * 12, directOffset);
        Files.write(path, data);
        try (var reader = RasterReader.open(path)) {
            assertEquals(1, reader.overviews().size());
            assertEquals(100, reader.overviewMetadata(0).geoReference().orElseThrow().west());
            assertEquals(8, reader.readOverview(0, 0, 0, 1, 1).floats()[0]);
        }

        child.doubles(33922, 0, 0, 0, 100, 200, 0);
        try (var reader = RasterReader.open(main.writeWithSubIfd(path, child, grandchild))) {
            assertEquals(2, reader.overviews().size());
            assertEquals(2, reader.overviewMetadata(0).geoReference().orElseThrow().stepX());
            assertEquals(4, reader.overviewMetadata(1).geoReference().orElseThrow().stepX());
        }
    }

    private static int subIfdOffset(ByteBuffer bytes, int offset) {
        int count = Short.toUnsignedInt(bytes.getShort(offset));
        for (int i = 0; i < count; i++) {
            int entry = offset + 2 + i * 12;
            if (Short.toUnsignedInt(bytes.getShort(entry)) == 330) return bytes.getInt(entry + 8);
        }
        throw new AssertionError("Fixture has no SubIFD");
    }

    @Test
    void omitsAnOverviewWhenItsDerivedStepCannotBeRepresented() throws IOException {
        var main = new ClassicTiffFixture(ByteOrder.LITTLE_ENDIAN, 2, 1);
        main.strips(1, main.floats(30, 40)).doubles(33550, 1e308, 1, 0)
                .doubles(33922, 0, 0, 0, -1e308, 0, 0);
        var child = new ClassicTiffFixture(ByteOrder.LITTLE_ENDIAN, 1, 1);
        child.strips(1, child.floats(30)).longs(254, 1);
        try (var reader = RasterReader.open(main.writeWithSubIfd(dir.resolve("large-grid.tif"), child))) {
            assertEquals(1e308, reader.metadata().geoReference().orElseThrow().east());
            assertTrue(reader.overviews().isEmpty());
        }
    }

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
            assertEquals(SampleType.Float32, m.sampleType());
            assertEquals(ByteOrder.LITTLE_ENDIAN, reader.storage().byteOrder());
            assertEquals(1, reader.storage().compression());
            assertEquals(1, reader.storage().predictor());
            assertFalse(reader.storage().tiled());
            assertEquals(3, reader.storage().blockWidth());
            assertEquals(2, reader.storage().blockHeight());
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
            assertEquals(ByteOrder.BIG_ENDIAN, reader.storage().byteOrder());
            assertEquals(8, reader.storage().compression());
            assertTrue(reader.storage().tiled());
            assertEquals(16, reader.storage().blockWidth());
            assertEquals(32, reader.storage().blockHeight());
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
            assertEquals(32946, reader.storage().compression());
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
            assertEquals(5, m.geoKeys().entries().size());
            assertEquals(4150, m.geoKeys().baseEpsg().orElseThrow());
            assertEquals(5729, m.geoKeys().verticalEpsg().orElseThrow());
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
            assertEquals(4978, reader.metadata().geoKeys().shortValue(2048).orElseThrow());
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
            case 258 -> 16;
            case 259 -> 7;
            case 262 -> 3;
            case 339 -> 6;
            default -> 2;
        };
        reject(pixel().shorts(tag, invalid), "tag-" + tag);
    }

    @Test
    void defaultsToUnsignedAndRejectsBadScalarTypesOrCounts() throws IOException {
        Path file = pixel().remove(339).write(dir.resolve("sample-format-default.tif"));
        try (var reader = RasterReader.open(file)) {
            assertEquals(SampleType.UInt32, reader.metadata().sampleType());
            assertEquals(0xc020_0000L, reader.readBand(0, 0, 0, 1, 1).value(0));
            assertEquals(1, reader.storage().planarConfiguration());
            assertThrows(IllegalArgumentException.class, () -> reader.readBand(1, 0, 0, 1, 1));
            assertThrows(IllegalArgumentException.class, () -> reader.readFloat(0, 0, 1, 1));
        }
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
        header[4] = 4;
        assertTrue(assertThrows(IOException.class, () -> RasterReader.open(Files.write(file, header)))
                .getMessage().contains("BigTIFF"));
        header[2] = 0;
        assertThrows(IOException.class, () -> RasterReader.open(Files.write(file, header)));
        header[2] = 42;
        header[4] = 8;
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
        reject(pixel().shorts(34735, 1, 1, 0, 1, 1026, 0, 1, 4), "citation-type");
        reject(pixel().shorts(34735, 1, 1, 0, 1, 3076, 34736, 1, 0).doubles(34736, 9001), "unit-type");
        reject(pixel().ascii(42113, "missing"), "invalid-nodata");
    }

    @Test
    void readsPointGridAndRetainsReferencedGeoKeyValues() throws IOException {
        Path file = pixel().shorts(34735, 1, 1, 1, 5,
                        1024, 0, 1, 1, 1025, 0, 1, 2, 3072, 0, 1, 32767,
                        65000, 34735, 2, 24, 65001, 34736, 2, 1, 100, 65535)
                .doubles(34736, 10, 12.25, -3.5)
                .doubles(33550, 2, 3, 0).doubles(33922, 1, 2, 0, 102, 194, 0)
                .write(dir.resolve("point-keys.tif"));
        try (var reader = RasterReader.open(file)) {
            var metadata = reader.metadata();
            assertEquals(RasterMetadata.RasterType.PixelIsPoint, metadata.rasterType());
            var grid = metadata.geoReference().orElseThrow();
            assertEquals(99, grid.west());
            assertEquals(201.5, grid.north());
            assertEquals(100, grid.centerX(0));
            assertEquals(200, grid.centerY(0));
            assertTrue(metadata.horizontalEpsg().isEmpty());
            assertEquals(32767, metadata.geoKeys().shortValue(3072).orElseThrow());
            assertEquals(1, metadata.geoKeys().minorRevision());
            assertArrayEquals(new int[]{100, 65535}, metadata.geoKeys().shorts(65000));
            assertArrayEquals(new double[]{12.25, -3.5}, metadata.geoKeys().doubles(65001));
        }
        Path latin = pixel().shorts(34735, 1, 1, 0, 1, 65002, 34737, 7, 2)
                .ascii(34737, "x|a|b cd|").write(dir.resolve("ascii-key.tif"));
        try (var reader = RasterReader.open(latin)) {
            assertEquals("a|b cd", reader.metadata().geoKeys().text(65002).orElseThrow());
        }
    }

    @Test
    void readsNorthUpMatrixAndRejectsConflictingOrRotatedGrids() throws IOException {
        double[] matrix = {2, 0, 0, 100, 0, -3, 0, 200, 0, 0, 2.5, 750, 0, 0, 0, 1};
        Path file = pixel().doubles(34264, matrix).write(dir.resolve("north-up.tif"));
        try (var reader = RasterReader.open(file)) {
            assertEquals(new RasterMetadata.GeoReference(100, 200, 102, 197, 2, -3, 2.5, 750),
                    reader.metadata().geoReference().orElseThrow());
        }
        reject(pixel().doubles(34264, matrix).doubles(33550, 2, 3, 0), "conflicting-matrix");
        matrix[1] = .25;
        reject(pixel().doubles(34264, matrix), "rotated-matrix");
    }

    @Test
    void evaluatesNoDataInTheStoredTypeAndValidatesBandXml() throws IOException {
        Path point = pixel().ascii(42113, "0.1")
                .ascii(42112, """
                        <GDALMetadata>
                          <Item name="DESCRIPTION" sample="0" role="Description">Height &amp; quality</Item>
                          <Item name="SCALE" sample="0" role="Scale" domain="derived">0.5</Item>
                          <Item name="OFFSET" sample="0" role="offset">-5</Item>
                          <Item name="NODATA_VALUES" sample="0">Some band metadata</Item>
                          <Item name="NODATA_VALUES" domain="notes">Some dataset metadata</Item>
                        </GDALMetadata>""")
                .write(dir.resolve("band-metadata.tif"));
        try (var reader = RasterReader.open(point)) {
            var md = reader.metadata();
            assertEquals((double) 0.1f, md.noData().orElseThrow());
            assertTrue(md.isNoData(0.1f));
            assertFalse(md.isValidSample(0.1f));
            assertFalse(md.isValidSample(Double.NaN));
            assertTrue(md.isValidSample(-2.5));
            assertEquals("Height & quality", md.bands().getFirst().description().orElseThrow());
            assertEquals(.5, md.bands().getFirst().scale().orElseThrow());
            assertEquals(-5, md.bands().getFirst().offset().orElseThrow());
            assertEquals(-2.5f, reader.readFloat(0, 0, 1, 1)[0]);
        }
        Path integer = pixel().remove(339).ascii(42113, "4294967295").write(dir.resolve("uint32-nodata.tif"));
        try (var reader = RasterReader.open(integer)) {
            assertEquals(4294967295d, reader.metadata().noData().orElseThrow());
        }
        reject(pixel().remove(339).ascii(42113, "4294967295.00000001"), "fractional-uint32-nodata");
        reject(pixel().remove(339).ascii(42113, "-1"), "negative-uint32-nodata");
        reject(pixel().ascii(42112, "<GDALMetadata><Item></GDALMetadata>"), "malformed-metadata");
        reject(pixel().tag(42112, 2, 0, new byte[0]), "empty-metadata-tag");
        byte[] xml = "<GDALMetadata/>".getBytes(StandardCharsets.UTF_8);
        reject(pixel().tag(42112, 2, xml.length, xml), "unterminated-metadata-tag");
        reject(pixel().ascii(42112, "<!DOCTYPE GDALMetadata><GDALMetadata/>"), "metadata-dtd");
        reject(pixel().ascii(42112, "<GDALMetadata><Item name=\"NODATA_VALUES\">0 1</Item></GDALMetadata>"),
                "mask-tuple");
        reject(pixel().ascii(42112, "<GDALMetadata><Item name=\"NODATA_VALUES\" sample=\"-1\">0 1</Item></GDALMetadata>"),
                "mask-tuple-explicit-dataset");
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
    void readsTiffLzwAndRequiresClearValidCodesAndAnEndMarker() throws IOException {
        var fixture = new ClassicTiffFixture(ByteOrder.LITTLE_ENDIAN, 3, 1)
                .shorts(258, 8).remove(339).shorts(259, 5);
        var hex = HexFormat.of();
        // 9-bit codes Clear, 'A', next dictionary entry ('AA'), EOI.
        Path file = fixture.strips(1, hex.parseHex("8010605010")).write(dir.resolve("lzw.tif"));
        try (var reader = RasterReader.open(file)) {
            assertArrayEquals(new byte[]{65, 65, 65}, reader.readBand(0, 0, 0, 3, 1).bytes());
        }
        for (String invalid : new String[]{"20c040", "8040a020", "80106050", "804b2020",
                "801060501000"}) {
            fixture.strips(1, hex.parseHex(invalid)).write(file);
            try (var reader = RasterReader.open(file)) {
                assertTrue(assertThrows(IOException.class, () -> reader.readBand(0, 0, 0, 1, 1))
                        .getMessage().contains("LZW"));
            }
        }
    }

    @Test
    void shortLzwWordsRespectPartialReadsAndTheReturnedByteCount() throws IOException {
        // Clear, 'A', 'B', 258 (AB), 260 (ABA), 259 (BA), EOI.
        var file = Files.write(dir.resolve("words.lzw"), HexFormat.of().parseHex("8010485028240e02"));
        try (var source = new LocalTiffSource(FileChannel.open(file), file, null)) {
            var decoder = new TiffLzwInputStream();
            byte[] expected = "ABABABABA".getBytes(StandardCharsets.US_ASCII);
            for (int chunk = 1; chunk <= expected.length + 1; chunk++) {
                decoder.resetBlock(new TiffInput(source, 0, source.size()));
                byte[] buffer = new byte[chunk + 2];
                for (int pos = 0; pos < expected.length; pos += chunk) {
                    Arrays.fill(buffer, (byte) 0x55);
                    int count = Math.min(chunk, expected.length - pos);
                    assertEquals(count, decoder.read(buffer, 1, chunk));
                    assertEquals(0x55, buffer[0]);
                    for (int i = 0; i < count; i++) assertEquals(expected[pos + i], buffer[i + 1]);
                    for (int i = count + 1; i < buffer.length; i++) assertEquals(0x55, buffer[i]);
                }
                assertEquals(-1, decoder.read());
            }
        }
    }

    @Test
    void lzwCrossesInputAndOutputBuffersAndResetsBetweenStrips() throws IOException {
        // Nine-bit Clear, 'A', 258..263 emit runs of one to seven bytes.
        // The first 64 KiB output buffer ends inside a six-byte run.
        var hex = HexFormat.of();
        byte[] a = hex.parseHex("801060503824160d07".repeat(2400) + "8080");
        byte[] b = hex.parseHex("8010a0503824160d07".repeat(2400) + "8080");
        var fixture = new ClassicTiffFixture(ByteOrder.BIG_ENDIAN, 67200, 2)
                .shorts(258, 8).remove(339).shorts(259, 5);
        var file = fixture.strips(1, a, b).write(dir.resolve("long-lzw.tif"));
        try (var reader = RasterReader.open(file)) {
            byte[] expected = new byte[134400];
            Arrays.fill(expected, 0, 67200, (byte) 'A');
            Arrays.fill(expected, 67200, 134400, (byte) 'B');
            assertArrayEquals(expected, reader.readBands(0, 0, 67200, 2).bytes());
        }
        fixture.strips(1, a, Arrays.copyOf(b, b.length - 1)).write(file);
        try (var reader = RasterReader.open(file)) {
            assertThrows(IOException.class, () -> reader.readBands(0, 0, 1, 2));
        }
    }

    // Raster Java 1f6b247 (levels 1 and 2 coincide, then Aircompressor 3),
    // GDAL 3.13.3 level 9 without content size, and libzstd 1.5.7 level 1.
    @ParameterizedTest
    @ValueSource(strings = {
            "28b52ffd803000040000dd01009c02000000000101010202020303030404040505050606060707070808"
                    + "080909090a0a0a0b0b0b0c0c0c0d0d04007d07a61a40dd03a87b00dcea09",
            "28b52ffd640003cd01009402000000010101020202030303040404050505060606070707080808090909"
                    + "0a0a0a0b0b0b0c0c0c0d0d04007d07a61ae01ee01e00b77a023616817b",
            "28b52ffd0060cd010094020000000101010202020303030404040505050606060707070808080909090a"
                    + "0a0a0b0b0b0c0c0c0d0d04007d07a61ae01ee01e00b77a02",
            "28b52ffd600003cd01009402000000010101020202030303040404050505060606070707080808090909"
                    + "0a0a0a0b0b0b0c0c0c0d0d04007d07a61ae01ee01e00b77a02"
    })
    void readsArchivedZstdFrames(String frame) throws IOException {
        var file = new ClassicTiffFixture(ByteOrder.LITTLE_ENDIAN, 32, 32)
                .shorts(258, 8).remove(339).shorts(259, 50000)
                .strips(32, HexFormat.of().parseHex(frame)).write(dir.resolve("archive.tif"));
        byte[] expected = new byte[1024];
        for (int i = 0; i < expected.length; i++) expected[i] = (byte) ((i % 32) / 3 + (i / 32) % 4);
        try (var reader = RasterReader.open(file)) {
            assertArrayEquals(expected, reader.readBand(0, 0, 0, 32, 32).bytes());
        }
    }

    @Test
    void reusesHuffmanTreesWithinAFrameOnly() throws IOException {
        var hex = HexFormat.of();
        // libzstd literal-only block followed by the same stream without the tree.
        String prefix = "28b52ffd0000";
        String first = "5c000002c20180106756080a0100";
        String repeat = "4d00000342016756080a0100";
        var expected = hex.parseHex("0000000001000100000000000100000000010001000101000001010000010101");
        var valid = hex.parseHex(prefix + first + repeat);
        var invalid = hex.parseHex(prefix + repeat.replaceFirst("4d", "4c") + repeat);
        var file = new ClassicTiffFixture(ByteOrder.LITTLE_ENDIAN, 32, 6)
                .shorts(258, 8).remove(339).shorts(259, 50000)
                .strips(2, valid, invalid, valid).write(dir.resolve("trees.tif"));
        try (var reader = RasterReader.open(file)) {
            assertArrayEquals(expected, reader.readBand(0, 0, 1, 32, 1).bytes());
            assertThrows(IOException.class, () -> reader.readBands(0, 0, 32, 6));
            assertArrayEquals(expected, reader.readBand(0, 0, 5, 32, 1).bytes());
        }
    }

    @Test
    void streamsMatchesAcrossWindowWrapAndChecksTheLastPartialStripe() throws IOException {
        // libzstd 1.5.7, window 128 KiB, two full blocks and a short tail.
        var frame = HexFormat.of().parseHex("28b52ffd04383c0200d403000102030405060708090a0b0c0d0e0f10"
                + "1112131415161718191a1b1c1d1e1f202122232425262728292a2b2c2d2e2f303132333435363738393a"
                + "3b3c01000dfc0fe4010a540000102c2d0100fbff39c0023d0000081b01003610020b53cae4");
        int size = 262171;
        var fixture = new ClassicTiffFixture(ByteOrder.LITTLE_ENDIAN, size, 1)
                .shorts(258, 8).remove(339).shorts(259, 50000);
        var file = fixture.strips(1, frame).write(dir.resolve("ring.tif"));
        byte[] expected = new byte[size];
        for (int i = 0; i < size; i++) expected[i] = (byte) (i % 61);
        try (var reader = RasterReader.open(file)) {
            assertArrayEquals(expected, reader.readBand(0, 0, 0, size, 1).bytes());
        }
        frame[frame.length - 1] ^= 1;
        fixture.strips(1, frame).write(file);
        try (var reader = RasterReader.open(file)) {
            assertThrows(IOException.class, () -> reader.readBands(0, 0, 1, 1));
        }
    }

    @Test
    void boundsZstdOutputAndRejectsTruncatedFramesAndTrailingBytes() throws IOException {
        var hex = HexFormat.of();
        // One Zstandard frame with a final raw block of six bytes.
        String frame = "28b52ffd2006310000010203030201";
        var fixture = new ClassicTiffFixture(ByteOrder.LITTLE_ENDIAN, 6, 1)
                .shorts(258, 8).remove(339).shorts(259, 50000);
        Path file = fixture.strips(1, hex.parseHex(frame)).write(dir.resolve("zstd.tif"));
        try (var reader = RasterReader.open(file)) {
            assertArrayEquals(new byte[]{1, 2, 3, 3, 2, 1}, reader.readBand(0, 0, 0, 6, 1).bytes());
        }
        for (String invalid : new String[]{frame.substring(0, frame.length() - 2), frame + "00", frame + frame,
                "28b52ffd2005310000010203030201", "28b52ffd2806310000010203030201"}) {
            fixture.strips(1, hex.parseHex(invalid)).write(file);
            try (var reader = RasterReader.open(file)) {
                assertTrue(assertThrows(IOException.class, () -> reader.readBand(0, 0, 0, 1, 1))
                        .getMessage().contains("ZSTD"));
            }
        }
    }

    @Test
    void isolatesZstdStripsAfterBadChecksumsAndIncorrectDecodedLengths() throws IOException {
        var hex = HexFormat.of();
        // Frames without a declared content size. Each strip must produce six bytes.
        var first = hex.parseHex("28b52ffd0000310000010203040506");
        var last = hex.parseHex("28b52ffd00003300007f"); // RLE
        for (String bad : List.of("28b52ffd00002900000102030405", "28b52ffd000039000001020304050607",
                "28b52ffd040031000001020304050600000000")) {
            Path file = new ClassicTiffFixture(ByteOrder.LITTLE_ENDIAN, 6, 3)
                    .shorts(258, 8).remove(339).shorts(259, 50000)
                    .strips(1, first, hex.parseHex(bad), last).write(dir.resolve("zstd-strips.tif"));
            try (var reader = RasterReader.open(file)) {
                assertThrows(IOException.class, () -> reader.readBands(0, 0, 1, 3));
                assertEquals(127, reader.readBands(5, 2, 1, 1).bytes()[0]);
                assertArrayEquals(new byte[]{1, 2, 3, 4, 5, 6}, reader.readBands(0, 0, 6, 1).bytes());
            }
        }
    }

    @Test
    void parallelZstdWindowsReconstructOffsetFloatRows() throws Exception {
        // Two raw ZSTD frames with different, pre-differenced Float32 rows.
        // Each row contains four copies of 1.0f or -2.0f respectively.
        var hex = HexFormat.of();
        String header = "28b52ffd2010810000";
        byte[] one = hex.parseHex(header + "3f000000410000008000000000000000");
        byte[] two = hex.parseHex(header + "c0000000400000000000000000000000");
        Path file = new ClassicTiffFixture(ByteOrder.BIG_ENDIAN, 4, 3).shorts(259, 50000).shorts(317, 3)
                .strips(1, one, two, one).write(dir.resolve("parallel-zstd.tif"));
        try (var reader = RasterReader.open(file); var pool = Executors.newFixedThreadPool(4)) {
            var reads = new ArrayList<Future<float[]>>();
            for (int i = 0; i < 32; i++) {
                int row = i % 2;
                reads.add(pool.submit(() -> reader.readFloat(2 - row, row, 2, 2)));
            }
            for (int i = 0; i < reads.size(); i++) {
                float[] expected = i % 2 == 0 ? new float[]{1, 1, -2, -2} : new float[]{-2, -2, 1, 1};
                assertArrayEquals(expected, reads.get(i).get());
            }
        }
    }

    @Test
    void floatingPointPredictorRetainsNanPayloadsAndSignedZero() throws IOException {
        // Significance planes, differenced across all 16 bytes, for four raw Float32 values.
        byte[] block = HexFormat.of().parseHex("789cab67fcdf70c8bed125eeaeb202d36ed73b003dc80722");
        for (ByteOrder order : new ByteOrder[]{ByteOrder.LITTLE_ENDIAN, ByteOrder.BIG_ENDIAN}) {
            Path file = new ClassicTiffFixture(order, 4, 1).shorts(259, 8).shorts(317, 3)
                    .strips(1, block).write(dir.resolve(order + "-predictor3.tif"));
            try (var reader = RasterReader.open(file)) {
                float[] values = reader.readFloat(0, 0, 4, 1);
                int[] bits = new int[values.length];
                for (int i = 0; i < bits.length; i++) {
                    bits[i] = Float.floatToRawIntBits(values[i]);
                }
                assertArrayEquals(new int[]{0x7fc1_2345, 0x8000_0000, 0x7f81_2345, 0xffc5_4321}, bits);
            }
        }
    }

    @Test
    void readsMultiBandWindowsAcrossSeparateAndInterleavedStrips() throws IOException {
        for (int planar : new int[]{1, 2}) {
            var fixture = new ClassicTiffFixture(ByteOrder.LITTLE_ENDIAN, 3, 2)
                    .shorts(277, 2).shorts(258, 8, 8).remove(339).shorts(284, planar);
            if (planar == 1) {
                fixture.strips(1, new byte[]{1, 101, 2, 102, 3, 103}, new byte[]{4, 104, 5, 105, 6, 106});
            } else {
                fixture.strips(1, new byte[]{1, 2, 3}, new byte[]{4, 5, 6},
                        new byte[]{101, 102, 103}, new byte[]{104, 105, 106});
            }
            Path file = fixture.write(dir.resolve("multiband-" + planar + ".tif"));
            try (var reader = RasterReader.open(file)) {
                assertArrayEquals(new byte[]{2, 102, 3, 103, 5, 105, 6, 106},
                        reader.readBands(1, 0, 2, 2).bytes());
                assertArrayEquals(new byte[]{102, 103, 105, 106}, reader.readBand(1, 1, 0, 2, 2).bytes());
            }
        }
    }

    @Test
    void reconstructsFloatingPointBytePlanesAcrossTransferBoundaries() throws IOException {
        int width = 20_010;
        // Two shuffled rows filled with 1.0f and -2.0f respectively.
        byte[] shuffled = new byte[2 * width * Float.BYTES];
        shuffled[0] = 0x3f;
        shuffled[width] = 0x41;
        shuffled[2 * width] = (byte) 0x80;
        shuffled[4 * width] = (byte) 0xc0;
        shuffled[5 * width] = 0x40;
        Path file = new ClassicTiffFixture(ByteOrder.LITTLE_ENDIAN, width, 2).shorts(259, 8).shorts(317, 3)
                .strips(2, deflate(shuffled)).write(dir.resolve("wide-predictor3.tif"));
        try (var reader = RasterReader.open(file)) {
            assertArrayEquals(new float[]{1, 1, 1, -2, -2, -2}, reader.readFloat(width - 3, 0, 3, 2));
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

        Path multiband = new ClassicTiffFixture(ByteOrder.LITTLE_ENDIAN, 40000, 30000)
                .shorts(277, 2).shorts(258, 32, 32).shorts(339, 3, 3).shorts(259, 8)
                .longs(273, 120).longs(279, 1).write(dir.resolve("multiband.tif"));
        try (var reader = RasterReader.open(multiband)) {
            assertThrows(IllegalArgumentException.class, () -> reader.readBands(0, 0, 40000, 30000));
            var clipped = RasterOperations.clip(reader, new RasterGrid.Window(0, 0, 40000, 30000));
            assertThrows(IllegalArgumentException.class, () -> clipped.readBands(0, 0, 40000, 30000));
            assertThrows(IllegalArgumentException.class, () -> clipped.readBands(0, 0, 40001, 1));
            assertThrows(IllegalArgumentException.class, () -> clipped.readBands(0, 0, 0, 1));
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
