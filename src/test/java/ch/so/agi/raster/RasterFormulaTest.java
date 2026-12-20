package ch.so.agi.raster;

import static org.junit.jupiter.api.Assertions.*;

import ch.so.agi.crs.GeoKeys;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RasterFormulaTest {
    @TempDir Path dir;

    private Path input(String name, int epsg, int vertical, double west) throws IOException {
        Path path = dir.resolve(name);
        var grid = RasterGrid.of(3, 1, west, 200, 1, -1,
                GeoKeys.projected(epsg, vertical == 0 ? OptionalInt.empty() : OptionalInt.of(vertical)));
        var metadata = RasterMetadata.numeric(grid, SampleType.UInt32, OptionalDouble.of(999),
                List.of(RasterMetadata.BandMetadata.EMPTY, RasterMetadata.BandMetadata.EMPTY));
        RasterWriter.write(path, metadata, RasterWriter.Options.DEFAULT, (x, y, w, h) -> {
            var values = new RasterSamples(SampleType.UInt32, 6);
            System.arraycopy(new int[]{-1, 0, 6, 2, 999, 10}, 0, values.ints(), 0, 6);
            return values;
        });
        return path;
    }

    @Test
    void evaluatesRawBandsAndRejectsInvalidExpressions() throws Exception {
        try (var reader = RasterReader.open(input("a", 2056, 5728, 100))) {
            var map = Map.of("A", reader);
            var ndvi = RasterOperations.calc("(A-A[1])/(A+A[1])", map);
            assertArrayEquals(new double[]{1, 0.5, Double.NaN}, ndvi.readBands(0, 0, 3, 1).doubles());
            assertTrue(ndvi.metadata().geoKeys().verticalEpsg().isEmpty());
            assertEquals(2056, ndvi.metadata().horizontalEpsg().orElseThrow());
            var result = RasterOperations.calc("if(isNoData(A), 0, A + 1e-5)", map);
            assertArrayEquals(new double[]{4294967295d + 1e-5, 6.00001, 0}, result.readBands(0, 0, 3, 1).doubles());
            assertEquals(508, RasterOperations.calc("A*0 + 2^3^2 - 2^2", map).readBands(1, 0, 1, 1).value(0));
            assertEquals(1, RasterOperations.calc("!(A < 0) && A == 6 || A > 10", map).readBands(1, 0, 1, 1).value(0));
            for (String expr : List.of("A/0", "A + nodata()", "sqrt(-A)", "1/(A * 1e308)", "log(A - A) > 0")) {
                assertTrue(Double.isNaN(RasterOperations.calc(expr, map).readBands(1, 0, 1, 1).value(0)), expr);
            }
            for (String expr : List.of("", "1", "B", "A[2]", "A[-1]", "A A", "A+", "unknown(A)", "if(A,2)",
                    "min(A)", "A[0", "A=3", "A+1e309", "-".repeat(10000) + "A")) {
                assertThrows(IllegalArgumentException.class, () -> RasterOperations.calc(expr, map), expr);
            }
        }
    }

    @Test
    void checksAllReadersAndAliasesThroughChains() throws Exception {
        var a = input("a", 2056, 0, 100);
        var b = input("b", 2056, 5728, 100);
        try (var first = RasterReader.open(a)) {
            RasterOperations.Result result;
            try (var second = RasterReader.open(b)) {
                var map = Map.of("A", first, "B", second);
                result = RasterOperations.clip(RasterOperations.calc("if(A>5, B, nodata())", map),
                        new RasterGrid.Window(1, 0, 2, 1));
                var replace = new RasterWriter.Options(RasterWriter.Container.AUTO, false, TiffCompression.DEFLATE,
                        1, 16, 16, RasterWriter.Overview.NEAREST, true);
                for (var alias : List.of(a, b, Files.createLink(dir.resolve("hard"), b),
                        Files.createSymbolicLink(dir.resolve("soft"), a))) {
                    assertThrows(IOException.class, () -> result.write(alias, replace));
                }
                try (var pool = Executors.newFixedThreadPool(2)) {
                    var left = pool.submit(() -> result.readBands(0, 0, 2, 1));
                    var right = pool.submit(() -> result.readBands(1, 0, 1, 1));
                    assertEquals(6, left.get().value(0));
                    assertTrue(Double.isNaN(right.get().value(0)));
                }
                for (Path other : List.of(input("c", 2056, 5729, 100), input("d", 21781, 0, 100),
                        input("e", 2056, 0, 101))) {
                    try (var third = RasterReader.open(other)) {
                        assertThrows(IllegalArgumentException.class, () -> RasterOperations.calc("A+B+C",
                                Map.of("A", first, "B", second, "C", third)));
                    }
                }
            }
            assertThrows(IOException.class, () -> result.readBands(0, 0, 1, 1));
        }
    }

    @Test
    void focalStatisticsAndInterpolationRespectMaskedCentres() throws Exception {
        var path = dir.resolve("masked");
        var data = RasterMetadata.numeric(3, 3, SampleType.Float64, OptionalDouble.of(99),
                List.of(RasterMetadata.BandMetadata.EMPTY));
        RasterWriter.write(path, data, RasterWriter.Options.DEFAULT, (x, y, w, h) -> {
            var samples = new RasterSamples(SampleType.Float64, 9);
            System.arraycopy(new double[]{1, 2, 3, 4, 99, 6, 7, 8, 200}, 0, samples.doubles(), 0, 9);
            return samples;
        }, (x, y, w, h) -> new byte[]{-1, -1, -1, -1, -1, -1, -1, -1, 0});
        try (var reader = RasterReader.open(path)) {
            var args = Map.of("A", reader);
            var expected = Map.of("focalMin", 1., "focalMax", 4., "focalSum", 7., "focalMean", 7. / 3,
                    "focalRange", 3., "focalMedian", 2., "focalCount", 3., "focalStdDev", Math.sqrt(14.) / 3,
                    "erode", 1., "dilate", 4.);
            for (var op : expected.entrySet()) {
                var result = RasterOperations.calc(op.getKey() + "(A,1)", args).readBands(0, 0, 3, 3).doubles();
                assertEquals(op.getValue(), result[0], 1e-14, op.getKey());
                assertTrue(Double.isNaN(result[4]) && Double.isNaN(result[8]));
            }
            var fill = RasterOperations.calc("fillNoData(A,2)", args);
            assertEquals((20 + 5.5) / 5.5, fill.readBands(1, 1, 1, 1).value(0), 1e-14);
            assertEquals((14 + 2.5) / 2.5, fill.readBands(2, 2, 1, 1).value(0), 1e-14);
            assertEquals(3, fill.readBands(2, 0, 1, 1).value(0));
            assertTrue(Double.isNaN(RasterOperations.calc("fillNoData(A/0,1)", args).readBands(0, 0, 1, 1).value(0)));
            var g = RasterOperations.calc("gaussian(A,1,1)", args);
            double u = Math.exp(-0.5);
            assertEquals((1 + 6 * u) / (1 + 2 * u), g.readBands(0, 0, 1, 1).value(0), 1e-14);
            double[][] kernel = {{1, 0, -1}};
            var c = RasterOperations.calc("convolve(A,K)", args, Map.of("K", kernel));
            kernel[0][0] = 13;
            assertArrayEquals(new double[]{2, 2, -2}, c.readBands(0, 0, 3, 1).doubles());
            for (String expr : List.of("focalMin(A,0)", "gaussian(A,1,0)", "fillNoData(A,-1)", "erode(A,1.1)",
                    "focalSum(dilate(A,255),2)", "convolve(A,X)", "focalMean(A,A)")) {
                assertThrows(IllegalArgumentException.class, () -> RasterOperations.calc(expr, args), expr);
            }
            for (double[][] bad : List.of(new double[][]{{1, 2}}, new double[][]{{1}, {2, 3}, {4}},
                    new double[][]{{Double.NaN}})) {
                assertThrows(IllegalArgumentException.class, () ->
                        RasterOperations.calc("convolve(A,K)", args, Map.of("K", bad)));
            }
        }
    }

    @Test
    void nestedFocalWindowsCrossTileEdgesAndUseIndependentScratch() throws Exception {
        Path source = dir.resolve("ramp");
        var data = RasterMetadata.numeric(521, 37, SampleType.Float64, OptionalDouble.empty(),
                List.of(RasterMetadata.BandMetadata.EMPTY));
        RasterWriter.write(source, data, RasterWriter.Options.DEFAULT, (x, y, w, h) -> {
            var tile = new RasterSamples(SampleType.Float64, w * h);
            for (int i = 0; i < w * h; i++) tile.doubles()[i] = x + i % w + 3 * (y + i / w);
            return tile;
        });
        try (var reader = RasterReader.open(source)) {
            var view = RasterOperations.calc("focalMean(erode(A,2)+dilate(A,1),3)-focalMedian(A,1)",
                    Map.of("A", reader));
            for (int x : new int[]{6, 31, 255, 256, 257, 512}) {
                assertEquals(x + 26, view.readBands(x, 10, 1, 1).value(0));
            }
            var expected = view.readBands(0, 0, 521, 37).doubles();
            var output = dir.resolve("parallel.tif");
            var options = new RasterWriter.Options(RasterWriter.Container.AUTO, false, TiffCompression.DEFLATE,
                    3, 32, 16, RasterWriter.Overview.NEAREST, false);
            RasterWriter.write(output, view, options, 4);
            try (var copy = RasterReader.open(output)) {
                assertArrayEquals(expected, copy.readBands(0, 0, 521, 37).doubles());
            }
        }
    }

    @Test
    void cancellationInFocalCompensationPreservesSmallRemainders() throws Exception {
        Path path = dir.resolve("cancellation");
        var data = RasterMetadata.numeric(5, 1, SampleType.Float64, OptionalDouble.empty(),
                List.of(RasterMetadata.BandMetadata.EMPTY));
        RasterWriter.write(path, data, RasterWriter.Options.DEFAULT, (x, y, w, h) -> {
            var tile = new RasterSamples(SampleType.Float64, 5);
            System.arraycopy(new double[]{1e40, 1e20, 1, -1e20, -1e40}, 0, tile.doubles(), 0, 5);
            return tile;
        });
        try (var r = RasterReader.open(path)) {
            var inputs = Map.of("A", r);
            assertEquals(1, RasterOperations.calc("focalSum(A,2)", inputs).readBands(2, 0, 1, 1).value(0));
            assertEquals(0.2, RasterOperations.calc("focalMean(A,2)", inputs).readBands(2, 0, 1, 1).value(0));
            var kernel = Map.of("K", new double[][]{{1, 1, 1, 1, 1}});
            assertEquals(1, RasterOperations.calc("convolve(A,K)", inputs, kernel).readBands(2, 0, 1, 1).value(0));
        }
    }
}
