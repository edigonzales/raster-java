package ch.so.agi.raster;

import static org.junit.jupiter.api.Assertions.*;

import ch.so.agi.crs.GeoKeys;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MosaicTest {
    @TempDir Path dir;

    private static final RasterWriter.Options TILED = new RasterWriter.Options(RasterWriter.Container.BIGTIFF,
            false, TiffCompression.ZSTD, 2, 16, 16, RasterWriter.Overview.NEAREST, true);

    private Path write(String name, double west, double north, int epsg, OptionalDouble noData, int... samples)
            throws IOException {
        var path = dir.resolve(name);
        var grid = RasterGrid.of(samples.length / 2, 1, west, north, 1, -1, GeoKeys.projected(epsg, OptionalInt.empty()));
        var data = RasterMetadata.numeric(grid, SampleType.UInt32, noData,
                List.of(RasterMetadata.BandMetadata.EMPTY, RasterMetadata.BandMetadata.EMPTY));
        RasterWriter.write(path, data, TILED, (x, y, w, h) -> {
            var result = new RasterSamples(SampleType.UInt32, 2 * w);
            System.arraycopy(samples, 2 * x, result.ints(), 0, 2 * w);
            return result;
        });
        return path;
    }

    @Test
    void lastValidWinsPerBandAndOutputIsIndependentOfWorkers() throws Exception {
        var first = write("a", 15, 100, 2056, OptionalDouble.of(0), -1, 2, 3, 0, 5, 6);
        var second = write("b", 16, 100, 2056, OptionalDouble.of(9), 9, 4, 7, 9);
        var third = write("c", 0, 99, 2056, OptionalDouble.empty(), 8, 10);
        var files = List.of(first, second, third);
        var serial = dir.resolve("serial");
        var parallel = dir.resolve("parallel");
        RasterOperations.mosaic(files, serial, TILED, OptionalDouble.of(42), 1);
        RasterOperations.mosaic(files, parallel, TILED, OptionalDouble.of(42), 4);
        assertEquals(-1, Files.mismatch(serial, parallel));
        try (var reader = RasterReader.open(parallel)) {
            assertTrue(reader.storage().bigTiff());
            assertEquals(18, reader.metadata().width());
            assertEquals(2, reader.metadata().height());
            assertEquals(42, reader.metadata().noData().orElseThrow());
            assertArrayEquals(new int[]{42, 42, -1, 2, 3, 4, 7, 6}, reader.readBands(14, 0, 4, 1).ints());
            assertArrayEquals(new int[]{8, 10, 42, 42}, reader.readBands(0, 1, 2, 1).ints());
        }
    }

    @Test
    void reusesSplitFloatingBlocksAcrossTilesWithoutMixingSourcesOrSentinels() throws Exception {
        var keys = GeoKeys.projected(2056, OptionalInt.empty());
        var options = new RasterWriter.Options(RasterWriter.Container.AUTO, false, TiffCompression.LZW,
                3, 64, 32, RasterWriter.Overview.NEAREST, false);
        var files = List.of(dir.resolve("a"), dir.resolve("b"));
        for (int i = 0; i < files.size(); i++) {
            int origin = i * 67;
            var grid = RasterGrid.of(67, 37, origin, 100, 1, -1, keys);
            var data = RasterMetadata.numeric(grid, SampleType.Float32, OptionalDouble.of(-1),
                    List.of(RasterMetadata.BandMetadata.EMPTY));
            RasterWriter.write(files.get(i), data, options, (x, y, w, h) -> {
                var samples = new RasterSamples(SampleType.Float32, w * h);
                for (int j = 0; j < samples.size(); j++) {
                    int col = origin + x + j % w;
                    samples.floats()[j] = switch (col) {
                        case 1 -> Float.NaN;
                        case 33 -> Float.POSITIVE_INFINITY;
                        case 67 -> -1;
                        case 98 -> -0.0f;
                        default -> (y + j / w) * 256 + col;
                    };
                }
                return samples;
            });
        }
        var cog = new RasterWriter.Options(RasterWriter.Container.AUTO, true, TiffCompression.ZSTD,
                3, 16, 16, RasterWriter.Overview.NEAREST, false);
        var target = dir.resolve("out");
        assertThrows(IOException.class, () -> RasterOperations.mosaic(files, target, cog, OptionalDouble.of(7), 4));
        assertFalse(Files.exists(target));
        RasterOperations.mosaic(files, target, cog, OptionalDouble.of(-42), 4);
        try (var reader = RasterReader.open(target)) {
            var actual = reader.readBands(0, 0, 134, 37).floats();
            for (int y = 0; y < 37; y++) {
                for (int x = 0; x < 134; x++) {
                    float expected = switch (x) {
                        case 1, 33, 67 -> -42;
                        case 98 -> -0.0f;
                        default -> y * 256 + x;
                    };
                    assertEquals(expected, actual[y * 134 + x]);
                }
            }
        }
    }

    @Test
    void rejectsInvalidLayoutsAndProtectsInputsAndExistingOutput() throws Exception {
        var none = OptionalDouble.empty();
        var left = write("left", 0, 100, 2056, none, 1, 2);
        var right = write("right", 32, 100, 2056, none, 3, 4);
        var files = List.of(left, right);
        var target = Files.writeString(dir.resolve("target"), "keep");
        assertThrows(IOException.class, () -> RasterOperations.mosaic(files, target, TILED));
        assertThrows(IOException.class, () -> RasterOperations.mosaic(files, target, TILED, OptionalDouble.of(4), 2));
        assertThrows(IOException.class, () -> RasterOperations.mosaic(files, target, TILED, OptionalDouble.of(-1), 1));
        assertThrows(IllegalArgumentException.class, () -> RasterOperations.mosaic(files, target, TILED, none, 0));
        assertThrows(IllegalArgumentException.class, () -> RasterOperations.mosaic(List.of(), target, TILED));
        for (var invalid : List.of(write("half", 1.5, 100, 2056, none, 2, 3),
                write("overflow", Integer.MAX_VALUE, 100, 2056, none, 1, 2),
                write("crs", 1, 100, 21781, none, 1, 2))) {
            assertThrows(IllegalArgumentException.class, () -> RasterOperations.mosaic(List.of(left, invalid), target, TILED));
        }
        var alias = Files.createLink(dir.resolve("alias"), right);
        assertThrows(IOException.class, () -> RasterOperations.mosaic(files, alias, TILED, OptionalDouble.of(0), 2));
        assertTrue(Files.isSameFile(alias, right));
        assertEquals("keep", Files.readString(target));
        try (var paths = Files.list(dir)) {
            assertFalse(paths.anyMatch(path -> path.getFileName().toString().startsWith(".raster-")));
        }
    }
}
