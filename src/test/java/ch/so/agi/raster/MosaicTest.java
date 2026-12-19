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
