package ch.so.agi.raster;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ch.so.agi.crs.GeoKeys;
import java.io.EOFException;
import java.io.IOException;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class JpegTest {
    @TempDir Path dir;

    // Two MCUs with restart interval 1. Each component is a zero DC difference
    // and an end-of-block, both encoded with the single one-bit Huffman code 0.
    private static ClassicTiffFixture strip(int h, int v, String scan) {
        String counts = "01" + "00".repeat(15);
        var bytes = HexFormat.of().parseHex("ffd8ffdb004300" + "01".repeat(64)
                + "ffc4002600" + counts + "00" + "10" + counts + "00"
                + "ffdd00040001ffc0001108" + (v == 2 ? "0010" : "0008") + (h == 2 ? "0020" : "0010")
                + "0301" + h + v + "00021100031100ffda000c03010002000300003f00" + scan);
        return new ClassicTiffFixture(ByteOrder.BIG_ENDIAN, 16 * h, 8 * v)
                .shorts(258, 8, 8, 8).shorts(259, 7).shorts(262, 6).shorts(277, 3)
                .shorts(339, 1, 1, 1).shorts(530, h, v).strips(8 * v, bytes);
    }

    @Test
    void decodesSamplingAndValidatesPastTheRequestedWindow() throws Exception {
        var file = dir.resolve("sample.tif");
        for (var fixture : List.of(strip(1, 1, "03ffd003ffd9"), strip(2, 1, "00ffd000ffd9"),
                strip(2, 2, "000fffd0000fffd9"))) {
            try (var reader = RasterReader.open(fixture.write(file))) {
                assertEquals(2, reader.metadata().photometricInterpretation());
                assertArrayEquals(new byte[]{-128, -128, -128}, reader.readBands(0, 0, 1, 1).bytes());
            }
        }
        for (String scan : List.of("03ffd103ffd9", "03ffd083ffd9", "03ffd003ffd900", "03ffd0ffd9")) {
            try (var reader = RasterReader.open(strip(1, 1, scan).write(file))) {
                assertThrows(IOException.class, () -> reader.readBand(0, 0, 0, 1, 1));
            }
        }
        for (var fixture : List.of(strip(1, 1, "").shorts(259, 6), strip(1, 1, "").shorts(317, 2),
                strip(1, 1, "").shorts(284, 2), strip(1, 1, "").shorts(531, 2),
                strip(1, 1, "").ascii(42113, "0"))) {
            fixture.write(file);
            assertThrows(IOException.class, () -> RasterReader.open(file));
        }
    }

    @Test
    void identifiesTruncatedTablesAndImageBlocks() throws Exception {
        var file = dir.resolve("truncated.tif");
        strip(1, 1, "03ffd003ffd9").tag(347, 7, 2, (byte) -1, (byte) -40).write(file);
        var tables = assertThrows(IOException.class, () -> RasterReader.open(file));
        assertEquals("Truncated JPEGTables", tables.getMessage());
        assertTrue(tables.getCause() instanceof EOFException);

        try (var reader = RasterReader.open(strip(1, 1, "03ffd003").write(file))) {
            var block = assertThrows(IOException.class, () -> reader.readBand(0, 0, 0, 1, 1));
            assertEquals("Truncated JPEG TIFF block 0", block.getMessage());
            assertTrue(block.getCause() instanceof EOFException);
        }
    }

    private static RasterWriter.Options options(int quality) {
        return new RasterWriter.Options(RasterWriter.Container.AUTO, true, TiffCompression.JPEG,
                1, 16, 16, RasterWriter.Overview.NEAREST, true, 0, quality);
    }

    private static RasterMetadata color(int bands, OptionalDouble noData) throws IOException {
        var grid = RasterGrid.of(65, 39, 100, 200, 1, -1, GeoKeys.projected(2056, OptionalInt.empty()));
        return new RasterMetadata(65, 39, SampleType.UInt8, 2, RasterMetadata.Alpha.NONE, grid.geoKeys(),
                RasterMetadata.RasterType.PixelIsArea, Optional.of(grid.reference()), noData,
                Collections.nCopies(bands, RasterMetadata.BandMetadata.EMPTY));
    }

    @Test
    void padsWithEdgeColoursAndReadsOverviewsConcurrently() throws Exception {
        var file = dir.resolve("rgb.tif");
        var data = color(3, OptionalDouble.empty());
        RasterWriter.write(file, data, options(100), (x, y, w, h) -> {
            var tile = new RasterSamples(SampleType.UInt8, w * h * 3);
            for (int i = 0; i < tile.size(); i += 3) {
                tile.bytes()[i] = (byte) 220;
                tile.bytes()[i + 1] = 30;
                tile.bytes()[i + 2] = 70;
            }
            return tile;
        });
        try (var reader = RasterReader.open(file); var pool = Executors.newFixedThreadPool(2)) {
            assertEquals(3, reader.overviews().size());
            var rgb = pool.submit(() -> reader.readBands(14, 14, 51, 25));
            var red = pool.submit(() -> reader.readBand(0, 64, 38, 1, 1));
            assertEquals(220, red.get().value(0), 2);
            var samples = rgb.get();
            for (int i = 0; i < samples.size(); i++) {
                assertEquals(switch (i % 3) { case 0 -> 220; case 1 -> 30; default -> 70; }, samples.value(i), 2);
            }
            for (int i = 0; i < reader.overviews().size(); i++) {
                var m = reader.overviewMetadata(i);
                assertEquals(7, reader.overviewStorage(i).compression());
                assertEquals(70, reader.readOverviewBand(i, 2, m.width() - 1, m.height() - 1, 1, 1).value(0), 2);
            }
        }
        var original = Files.readAllBytes(file);
        Files.write(file, Arrays.copyOf(original, original.length - 1));
        var target = dir.resolve("target.tif");
        Files.writeString(target, "keep");
        try (var reader = RasterReader.open(file)) {
            assertThrows(IOException.class, () -> RasterWriter.write(target, reader, options(85), 3));
        }
        assertEquals("keep", Files.readString(target));
        try (var files = Files.list(dir)) {
            assertTrue(files.noneMatch(p -> p.getFileName().toString().startsWith(".raster-")));
        }
    }

    @Test
    void preservesHighFrequenciesAndExtremeDcChangesWithParallelTiles() throws Exception {
        var input = dir.resolve("pattern.tif");
        var serial = dir.resolve("serial.tif");
        var parallel = dir.resolve("parallel.tif");
        // A checkerboard reaches scan position 63. Adjacent black and white
        // blocks force the largest DC difference at quality 100.
        var samples = new RasterSamples(SampleType.UInt8, 65 * 39 * 3);
        for (int y = 0; y < 39; y++) {
            for (int x = 0; x < 65; x++) {
                int pixel = x < 16 ? x / 8 : (x + y) % 2;
                int offset = (65 * y + x) * 3;
                Arrays.fill(samples.bytes(), offset, offset + 3, (byte) (255 * pixel));
            }
        }
        RasterWriter.write(input, color(3, OptionalDouble.empty()), RasterWriter.Options.DEFAULT,
                (x, y, w, h) -> samples);
        try (var reader = RasterReader.open(input)) {
            assertThrows(IllegalArgumentException.class, () -> RasterWriter.write(parallel, reader, options(85), 0));
            assertThrows(IOException.class, () -> RasterWriter.write(input, reader, options(85), 4));
            for (int quality : new int[]{1, 65, 100}) {
                RasterWriter.write(serial, reader, options(quality));
                RasterWriter.write(parallel, reader, options(quality), 4);
                assertEquals(-1, Files.mismatch(serial, parallel));
            }
        }
        try (var reader = RasterReader.open(parallel)) {
            var actual = reader.readBands(0, 0, 65, 39);
            for (int i = 0; i < samples.size(); i++) assertEquals(samples.value(i), actual.value(i), 2);
        }
    }

    @Test
    void rejectsLossOfSemanticsAndInvalidQuality() throws Exception {
        var output = dir.resolve("bad.tif");
        for (int quality : new int[]{0, 101}) assertThrows(IllegalArgumentException.class, () -> options(quality));
        var numeric = RasterMetadata.numeric(65, 39, SampleType.UInt8, OptionalDouble.empty(),
                Collections.nCopies(3, RasterMetadata.BandMetadata.EMPTY));
        for (var data : List.of(numeric, color(4, OptionalDouble.empty()), color(3, OptionalDouble.of(0)))) {
            assertThrows(IllegalArgumentException.class,
                    () -> RasterWriter.write(output, data, options(85), (x, y, w, h) -> null));
        }
        assertFalse(Files.exists(output));
    }
}
