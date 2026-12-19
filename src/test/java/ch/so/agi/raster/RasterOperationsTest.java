package ch.so.agi.raster;

import static ch.so.agi.raster.RasterOperations.Resampling.BILINEAR;
import static ch.so.agi.raster.RasterOperations.Resampling.MAX;
import static ch.so.agi.raster.RasterOperations.Resampling.NEAREST;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ch.so.agi.crs.CrsCatalog;
import ch.so.agi.crs.GeoKeys;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RasterOperationsTest {
    // GeoTools WKT1 for the LV95 case used by pointcloud-java's HAG consumer.
    private static final String LV95 = """
            PROJCS["CH1903+ / LV95",
              GEOGCS["CH1903+",
                DATUM["CH1903+",
                  SPHEROID["Bessel 1841",6377397.155,299.1528128,AUTHORITY["EPSG","7004"]],
                  TOWGS84[674.374,15.056,405.346,0,0,0,0],AUTHORITY["EPSG","6150"]],
                PRIMEM["Greenwich",0,AUTHORITY["EPSG","8901"]],
                UNIT["degree",0.017453292519943295],
                AXIS["Geodetic longitude",EAST],AXIS["Geodetic latitude",NORTH],AUTHORITY["EPSG","4150"]],
              PROJECTION["Oblique_Mercator",AUTHORITY["EPSG","9815"]],
              PARAMETER["longitude_of_center",7.439583333333333],PARAMETER["latitude_of_center",46.952405555555565],
              PARAMETER["azimuth",90],PARAMETER["scale_factor",1],
              PARAMETER["false_easting",2600000],PARAMETER["false_northing",1200000],
              PARAMETER["rectified_grid_angle",90],UNIT["m",1],
              AXIS["Easting",EAST],AXIS["Northing",NORTH],AUTHORITY["EPSG","2056"]]
            """;

    @TempDir Path dir;

    @Test
    void chainsConcurrentWindowsAndWritesBothCogPassesWhileReaderIsOpen() throws Exception {
        var keys = GeoKeys.projected(2056, OptionalInt.of(5728));
        var grid = RasterGrid.of(70, 38, 100, 200, 1, -1, keys);
        var metadata = RasterMetadata.numeric(grid, SampleType.Float64, OptionalDouble.of(-9999),
                List.of(RasterMetadata.BandMetadata.EMPTY, RasterMetadata.BandMetadata.EMPTY));
        var options = new RasterWriter.Options(RasterWriter.Container.AUTO, true, TiffCompression.ZSTD, 3,
                16, 16, RasterWriter.Overview.NEAREST, true);
        var path = dir.resolve("computed.tif");
        RasterWriter.write(path, metadata, options, (x, y, w, h) -> {
            var pixels = new RasterSamples(SampleType.Float64, w * h * 2);
            for (int j = 0; j < h; j++) {
                for (int i = 0; i < w; i++) {
                    int index = 2 * (j * w + i);
                    pixels.doubles()[index] = 100 * (y + j) + x + i + 0.25;
                    pixels.doubles()[index + 1] = 1;
                }
            }
            return pixels;
        });
        var output = dir.resolve("result.tif");
        RasterOperations.Result result;
        try (var reader = RasterReader.open(path)) {
            var clipped = RasterOperations.clip(reader, new RasterGrid.Window(2, 2, 66, 34));
            var target = RasterGrid.of(33, 17, 102, 198, 2, -2, keys);
            result = RasterOperations.align(clipped, target, MAX, CrsCatalog.load());
            assertThrows(IllegalArgumentException.class, () -> result.readBands(32, 16, 2, 1));
            try (var pool = Executors.newFixedThreadPool(2)) {
                var first = pool.submit(() -> result.readBands(0, 0, 2, 1));
                var second = pool.submit(() -> result.readBands(1, 0, 2, 1));
                assertArrayEquals(new double[]{303.25, 1, 305.25, 1}, first.get().doubles());
                assertArrayEquals(new double[]{305.25, 1, 307.25, 1}, second.get().doubles());
            }
            for (var alias : List.of(path, Files.createLink(dir.resolve("hard"), path),
                    Files.createSymbolicLink(dir.resolve("soft"), path))) {
                assertThrows(IOException.class, () -> result.write(alias, options));
            }
            result.write(output, options);
            assertEquals(0.25, reader.readBand(0, 0, 0, 1, 1).value(0));
        }
        assertEquals(33, result.metadata().width());
        assertThrows(IOException.class, () -> result.readBands(0, 0, 1, 1));
        assertThrows(IOException.class, () -> result.write(output, options));
        try (var reader = RasterReader.open(output)) {
            assertEquals(5728, reader.metadata().geoKeys().verticalEpsg().orElseThrow());
            assertEquals(50000, reader.overviewStorage(0).compression());
            assertEquals(2, reader.overviews().size());
            assertArrayEquals(new double[]{3567.25, 1}, reader.readBands(32, 16, 1, 1).doubles());
            assertArrayEquals(new double[]{3567.25, 1}, reader.readOverview(0, 16, 8, 1, 1).doubles());
            assertArrayEquals(new double[]{3567.25, 1}, reader.readOverview(1, 8, 4, 1, 1).doubles());
        }
    }

    @Test
    void validatesComputedGridKeysAndBandCount() throws IOException {
        var keys = GeoKeys.projected(2056, OptionalInt.empty());
        assertEquals(2056, keys.horizontalEpsg().orElseThrow());
        assertTrue(keys.verticalEpsg().isEmpty());
        assertThrows(IllegalArgumentException.class, () -> GeoKeys.projected(32767, OptionalInt.empty()));
        assertThrows(IllegalArgumentException.class, () -> GeoKeys.projected(2056, OptionalInt.of(0)));
        assertThrows(IllegalArgumentException.class,
                () -> RasterMetadata.numeric(1, 1, SampleType.UInt8, OptionalDouble.empty(), List.of()));
    }

    @Test
    void mapsHalfOpenEdgesAndSnapsPointRasterBoundsOutwards() throws IOException {
        var fixture = new ClassicTiffFixture(ByteOrder.LITTLE_ENDIAN, 4, 3);
        fixture.strips(3, fixture.floats(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11))
                .doubles(33550, 2, 4, 2)
                .doubles(33922, 0, 0, 0, 11, 18, 100)
                .shorts(34735, 1, 1, 0, 3, 1024, 0, 1, 1, 1025, 0, 1, 2, 3072, 0, 1, 2056);
        Path path = fixture.write(dir.resolve("point.tif"));
        try (var source = RasterReader.open(path)) {
            var grid = RasterGrid.from(source.metadata());
            assertEquals(11, grid.centerX(0));
            assertEquals(18, grid.centerY(0));
            assertEquals(0, grid.column(10));
            assertEquals(0, grid.column(Math.nextDown(12.0)));
            assertEquals(1, grid.column(12));
            assertEquals(3, grid.column(Math.nextDown(18.0)));
            assertEquals(-1, grid.column(18));
            assertEquals(0, grid.row(20));
            assertEquals(0, grid.row(Math.nextUp(16.0)));
            assertEquals(1, grid.row(16));
            assertEquals(2, grid.row(Math.nextUp(8.0)));
            assertEquals(-1, grid.row(8));
            assertEquals(-1, grid.row(Double.NaN));
            assertEquals(0, RasterOperations.sample(source, 0, 10, 20).orElseThrow());
            assertEquals(5, RasterOperations.sample(source, 0, 12, 16).orElseThrow());
            assertTrue(RasterOperations.sample(source, 0, 18, 19).isEmpty());
            assertEquals(new RasterGrid.Window(0, 0, 2, 3),
                    grid.snapAndClip(new RasterGrid.Bounds(9, 11, 14, 19)));
            var clipped = RasterOperations.clip(source, new RasterGrid.Bounds(12, 12, 30, 20));
            assertArrayEquals(new float[]{1, 2, 3, 5, 6, 7}, clipped.readBands(0, 0, 3, 2).floats());
            assertEquals(new RasterMetadata.GeoReference(12, 20, 18, 12, 2, -4, 2, 100),
                    clipped.metadata().geoReference().orElseThrow());
            assertEquals(RasterMetadata.RasterType.PixelIsPoint, clipped.metadata().rasterType());
            assertThrows(IllegalArgumentException.class,
                    () -> RasterOperations.clip(source, new RasterGrid.Bounds(18, 8, 20, 20)));
            assertThrows(IOException.class, () -> clipped.write(path, new RasterWriter.Options(
                    RasterWriter.Container.AUTO, false, TiffCompression.NONE, 1, 16, 16,
                    RasterWriter.Overview.NEAREST, true)));
        }
    }

    @Test
    void rejectsAmbiguousCentresAndPreservesIdenticalNearestSamples() throws IOException {
        var keys = keys(2056, 0, 0);
        double west = 2600000;
        double delta = 1.1 * Math.ulp(west);
        double[] values = {20, 21, 22, 23, 24, 25, 26, 27};
        try (var reader = RasterReader.open(doubles("ambiguous.tif", 8, 1, west, 1, delta, -1, 0, -1, values))) {
            assertArrayEquals(values, reader.readBands(0, 0, 8, 1).doubles());
            assertThrows(IllegalArgumentException.class, () -> RasterGrid.from(reader.metadata()));
        }
        assertThrows(IllegalArgumentException.class, () -> RasterGrid.of(1, 8, 0, west, 1, -delta, keys));
        assertThrows(IllegalArgumentException.class, () -> RasterGrid.of(4, 1, 1e16, 1, 3, -1, keys));
        double step = 2 * Math.ulp(west);
        try (var reader = RasterReader.open(doubles("precise.tif", 4, 2, west, west, step, -step, 0, -1, values))) {
            var grid = RasterGrid.from(reader.metadata());
            for (int x = 0; x < 4; x++) assertEquals(x, grid.column(grid.centerX(x)));
            for (int y = 0; y < 2; y++) assertEquals(y, grid.row(grid.centerY(y)));
            var result = RasterOperations.align(reader, grid, NEAREST, CrsCatalog.load());
            assertArrayEquals(values, result.readBands(0, 0, 4, 2).doubles());
        }
    }

    @Test
    void retainsOddOverviewExtentsAtZeroWithoutAcceptingInconsistentBounds() throws IOException {
        Path cog = dir.resolve("odd.cog.tif");
        try (var input = RasterReader.open(doubles("odd.tif", 33, 33, -33, 33, 1, -1, 0, -1, new double[33 * 33]))) {
            RasterWriter.write(cog, input, new RasterWriter.Options(RasterWriter.Container.AUTO, true,
                    TiffCompression.DEFLATE, 1, 16, 16, RasterWriter.Overview.NEAREST, false));
        }
        try (var reader = RasterReader.open(cog)) {
            for (int i = 0; i < 2; i++) {
                var grid = RasterGrid.from(reader.overviewMetadata(i));
                assertEquals(i == 0 ? 17 : 9, grid.width());
                assertEquals(grid.width(), grid.height());
                assertEquals(0, grid.edgeX(grid.width()));
                assertEquals(0, grid.edgeY(grid.height()));
                var aligned = RasterOperations.align(reader, grid, NEAREST, CrsCatalog.load());
                Path output = dir.resolve("level-" + i + ".tif");
                aligned.write(output, RasterWriter.Options.DEFAULT);
                try (var result = RasterReader.open(output)) {
                    var stored = RasterGrid.from(result.metadata());
                    assertEquals(grid.width(), stored.width());
                    assertEquals(grid.height(), stored.height());
                    assertEquals(0, stored.edgeX(stored.width()), Math.ulp(33.0));
                    assertEquals(0, stored.edgeY(stored.height()), Math.ulp(33.0));
                    assertEquals(0, result.readBand(0, 0, 0, 1, 1).value(0));
                }
                var bad = new RasterMetadata.GeoReference(-33, 33, 1e-6, 0,
                        grid.reference().stepX(), grid.reference().stepY());
                assertThrows(IllegalArgumentException.class,
                        () -> new RasterGrid(grid.width(), grid.height(), bad, grid.geoKeys()));
            }
        }
    }

    @Test
    void rejectsUnresolvedHeightDeclaredOnBothSides() throws IOException {
        var catalog = CrsCatalog.load();
        try (var dem = RasterReader.open(doubles("dem.tif", 1, 1, 0, 1, 1, -1, 5728, -1, 400))) {
            assertEquals(400, RasterOperations.sample(dem, 0, .5, .5, catalog, LV95).orElseThrow());
            for (String vertical : new String[]{"VERT_CS[\"Unknown\",AUTHORITY[\"EPSG\",\"5773\"]]",
                    "VERTCRS[\"Unsupported\",CS[vertical,2]]",
                    "BOUNDCRS[SOURCECRS[VERTCRS[\"Unresolved\",CS[vertical,1]]]]"}) {
                String wkt = "COMPD_CS[\"Compound\"," + LV95 + "," + vertical + "]";
                assertThrows(IllegalArgumentException.class,
                        () -> RasterOperations.sample(dem, 0, .5, .5, catalog, wkt));
            }
            for (int code : new int[]{5773, 32767}) {
                var target = RasterGrid.of(1, 1, 0, 1, 1, -1, keys(2056, code, 0));
                assertThrows(IllegalArgumentException.class, () -> RasterOperations.align(dem, target, NEAREST, catalog));
            }
        }
    }

    @Test
    void handlesVeryLargeCoordinatesAndKeepsIdenticalGridCentres() throws IOException {
        var overflow = RasterGrid.of(2, 1, -1e308, 1, 1e308, -1, keys(2056, 0, 0));
        assertEquals(1, overflow.column(8e307));
        assertEquals(1, overflow.column(0));
        assertEquals(0, overflow.column(-Double.MIN_VALUE));
        Path path = doubles("precise.tif", 4, 2, 1e16, 1e16 + 100, 5, -8, 0,
                Double.NaN, 1, 2, 3, 4, 5, 6, 7, 8);
        try (var source = RasterReader.open(path)) {
            var grid = RasterGrid.from(source.metadata());
            assertEquals(1, grid.column(grid.edgeX(1)));
            assertEquals(0, grid.column(Math.nextDown(grid.edgeX(1))));
            var result = RasterOperations.align(source, grid, BILINEAR, CrsCatalog.load());
            assertArrayEquals(new double[]{1, 2, 3, 4, 5, 6, 7, 8}, result.readBands(0, 0, 4, 2).doubles());
        }
    }

    @Test
    void clipsAnUnreferencedRasterAndKeepsExactUnsignedNearestSamples() throws IOException {
        var unsigned = ByteBuffer.allocate(8 * Integer.BYTES).order(ByteOrder.LITTLE_ENDIAN);
        for (int value : new int[]{-1, Integer.MIN_VALUE, 0, 8, 3, 4, 5, 6}) unsigned.putInt(value);
        var fixture = new ClassicTiffFixture(ByteOrder.LITTLE_ENDIAN, 4, 2).shorts(339, 1)
                .strips(2, unsigned.array());
        try (var source = RasterReader.open(fixture.write(dir.resolve("pixel.tif")))) {
            var clip = RasterOperations.clip(source, new RasterGrid.Window(1, 0, 2, 1));
            assertFalse(clip.metadata().geoReference().isPresent());
            assertArrayEquals(new int[]{Integer.MIN_VALUE, 0}, clip.readBands(0, 0, 2, 1).ints());
            assertThrows(IllegalArgumentException.class, () -> RasterOperations.sample(source, 0, 0, 0));
        }
        fixture.doubles(33550, 1, 1, 0).doubles(33922, 0, 0, 0, 100, 200, 0)
                .shorts(34735, 1, 1, 0, 2, 1024, 0, 1, 1, 3072, 0, 1, 2056);
        try (var source = RasterReader.open(fixture.write(dir.resolve("unsigned.tif")))) {
            var catalog = CrsCatalog.load();
            var target = RasterGrid.of(5, 2, 99, 200, 1, -1, keys(2056, 0, 0));
            var nearest = RasterOperations.align(source, target, NEAREST, catalog);
            assertArrayEquals(new int[]{-1, Integer.MIN_VALUE, 0, 8}, nearest.readBands(1, 0, 4, 1).ints());
            assertThrows(IOException.class, () -> nearest.readBands(0, 0, 5, 1));
            var explicit = RasterOperations.align(source, target, NEAREST, catalog, OptionalDouble.of(21));
            assertArrayEquals(new int[]{21, -1, Integer.MIN_VALUE, 0, 8}, explicit.readBands(0, 0, 5, 1).ints());
            var colliding = RasterOperations.align(source, target, NEAREST, catalog, OptionalDouble.of(0));
            assertThrows(IOException.class, () -> colliding.readBands(0, 0, 5, 1));
            var fractional = RasterGrid.of(1, 1, 100.5, 200, 1, -1, keys(2056, 0, 0));
            var bilinear = RasterOperations.align(source, fractional, BILINEAR, catalog);
            assertEquals(SampleType.Float64, bilinear.metadata().sampleType());
            assertEquals((4294967295d + 2147483648d) / 2, bilinear.readBands(0, 0, 1, 1).value(0));
        }
    }

    @Test
    void renormalizesBilinearWeightsAndSeparatesMissingFromSentinelCollisions() throws IOException {
        Path path = doubles("invalid.tif", 3, 3, 100, 200, 1, -1, 0,
                -9999, 1, -9999, 7, 3, 5, Double.POSITIVE_INFINITY, Double.NaN, -9999, -9999);
        try (var source = RasterReader.open(path)) {
            var catalog = CrsCatalog.load();
            var target = RasterGrid.of(3, 3, 100.5, 199.5, 1, -1, keys(2056, 0, 0));
            var result = RasterOperations.align(source, target, BILINEAR, catalog);
            assertArrayEquals(new double[]{3, 6, -9999, 4, 5, -9999, -9999, -9999, -9999},
                    result.readBands(0, 0, 3, 3).doubles());
            assertTrue(RasterOperations.sample(source, 0, 101.5, 199.5).isEmpty());
            assertTrue(RasterOperations.sample(source, 0, 102.5, 198.5).isEmpty());
            assertTrue(RasterOperations.sample(source, 0, 100.5, 197.5).isEmpty());
        }
        Path collision = doubles("collision.tif", 2, 1, 100, 200, 1, -1, 0, 0, -1, 1);
        try (var source = RasterReader.open(collision)) {
            var target = RasterGrid.of(1, 1, 100.5, 200, 1, -1, keys(2056, 0, 0));
            var catalog = CrsCatalog.load();
            var same = RasterOperations.align(source, target, BILINEAR, catalog);
            assertThrows(IOException.class, () -> same.readBands(0, 0, 1, 1));
            var explicit = RasterOperations.align(source, target, BILINEAR, catalog, OptionalDouble.of(Double.NaN));
            assertEquals(0, explicit.readBands(0, 0, 1, 1).value(0));
        }
    }

    @Test
    void aggregatesNegativeMaximaAcrossAlignedPartialAndDisjointExtents() throws IOException {
        Path path = doubles("negative.tif", 5, 3, 102, 200, 1, -1, 5728,
                -9999, -7, -9999, -6, Double.NaN, -8, -2, -9, -3, -5, -4, -1, -9, Double.NaN, -9999, -10);
        try (var source = RasterReader.open(path)) {
            var catalog = CrsCatalog.load();
            var target = RasterGrid.of(4, 3, 100, 202, 2, -2, keys(2056, 0, 0));
            var max = RasterOperations.align(source, target, MAX, catalog);
            assertArrayEquals(new double[]{-9999, -9999, -9999, -9999, -9999, -2, -3, -4, -9999, -1, -9999, -10},
                    max.readBands(0, 0, 4, 3).doubles());
            assertArrayEquals(new double[]{-3, -4, -9999, -10}, max.readBands(2, 1, 2, 2).doubles());
            var distant = RasterGrid.of(2, 1, 128, 202, 2, -2, keys(2056, 5728, 0));
            assertArrayEquals(new double[]{-9999, -9999},
                    RasterOperations.align(source, distant, MAX, catalog).readBands(0, 0, 2, 1).doubles());
            assertEquals(5728, max.metadata().geoKeys().verticalEpsg().orElseThrow());

            assertThrows(IllegalArgumentException.class, () -> RasterOperations.align(source,
                    RasterGrid.of(4, 3, 100, 202, 2, -2, keys(2056, 5729, 0)), MAX, catalog));
            assertThrows(IllegalArgumentException.class, () -> RasterOperations.align(source,
                    RasterGrid.of(4, 3, 100, 202, 2, -2, keys(3857, 0, 0)), NEAREST, catalog));
            assertThrows(IllegalArgumentException.class, () -> RasterOperations.align(source,
                    RasterGrid.of(4, 3, 100, 202, 2, -2, keys(2056, 0, 9002)), NEAREST, catalog));
            assertThrows(IllegalArgumentException.class, () -> RasterOperations.align(source,
                    RasterGrid.of(4, 3, 100, 202, 2, -2, GeoKeys.EMPTY), NEAREST, catalog));
            assertThrows(IllegalArgumentException.class, () -> RasterOperations.align(source,
                    RasterGrid.of(4, 3, 101, 202, 2, -2, keys(2056, 0, 0)), MAX, catalog));
            assertThrows(IllegalArgumentException.class, () -> RasterOperations.align(source,
                    RasterGrid.of(4, 3, 102, 200, 1.5, -2, keys(2056, 0, 0)), MAX, catalog));

            var compare = catalog.compare(keys(2056, 5728, 0), keys(2056, 0, 0));
            assertEquals(CrsCatalog.Compatibility.MATCH, compare.horizontal());
            assertEquals(CrsCatalog.Compatibility.UNKNOWN, compare.vertical());
        }
    }

    @Test
    void keepsSmallBilinearWeightsAndProductRoundingRemainders() throws IOException {
        var catalog = CrsCatalog.load();
        for (double x : new double[]{1e-17, -1e-17}) {
            Path path = doubles(x > 0 ? "tiny-right.tif" : "tiny-left.tif", 4, 1, -1.5, 1, 1, -1, 0,
                    -9999, x < 0 ? 7 : -9999, -9999, x > 0 ? 7 : -9999, -9999);
            try (var source = RasterReader.open(path)) {
                double step = Math.ulp(x) * 4;
                var target = RasterGrid.of(1, 1, x - step / 2, 1, step, -1, keys(2056, 0, 0));
                var result = RasterOperations.align(source, target, BILINEAR, catalog);
                assertEquals(x, target.centerX(0));
                assertEquals(7, result.readBands(0, 0, 1, 1).value(0));
            }
        }
        Path path = doubles("product.tif", 2, 1, 0, 1, 1, -1, 0,
                -9999, 13_510_798_882_111_492d, -4_503_599_627_370_497d);
        try (var source = RasterReader.open(path)) {
            var target = RasterGrid.of(1, 1, 0.75, 1, 1, -1, keys(2056, 0, 0));
            assertEquals(0.25, RasterOperations.align(source, target, BILINEAR, catalog)
                    .readBands(0, 0, 1, 1).value(0));
        }
    }

    @Test
    void keepsPositiveBilinearContributionsBelowDoubleWeightRange() throws IOException {
        double x = 1e-170;
        double step = Math.ulp(x) * 4;
        var keys = keys(2056, 0, 0);
        var target = RasterGrid.of(1, 1, x - step / 2, -x + step / 2, step, -step, keys);
        var catalog = CrsCatalog.load();
        var values = new double[16];
        Arrays.fill(values, -9999);
        values[10] = 7;
        Path diagonal = doubles("diagonal.tif", 4, 4, -1.5, 1.5, 1, -1, 0, -9999, values);
        try (var source = RasterReader.open(diagonal)) {
            assertEquals(7, RasterOperations.align(source, target, BILINEAR, catalog)
                    .readBands(0, 0, 1, 1).value(0));
        }
        values[5] = 0;
        values[10] = Double.MAX_VALUE;
        Path mixed = doubles("mixed-weights.tif", 4, 4, -1.5, 1.5, 1, -1, 0, -9999, values);
        try (var source = RasterReader.open(mixed)) {
            double expected = Double.MAX_VALUE * x * x;
            assertEquals(expected, RasterOperations.align(source, target, BILINEAR, catalog)
                    .readBands(0, 0, 1, 1).value(0), 2 * Math.ulp(expected));
        }
        Path linear = doubles("underflow-axis.tif", 2, 1, -1.5, 1, 3, -1, 0, -9999, -9999, 7);
        try (var source = RasterReader.open(linear)) {
            var subnormal = RasterGrid.of(1, 1, 0, 1, 2 * Double.MIN_VALUE, -1, keys);
            assertEquals(7, RasterOperations.align(source, subnormal, BILINEAR, catalog)
                    .readBands(0, 0, 1, 1).value(0));
        }
    }

    @Test
    void alignsDecimalMaxGridOriginsAcrossZero() throws IOException {
        double[] values = new double[16];
        for (int i = 0; i < values.length; i++) values[i] = i;
        Path path = doubles("decimal.tif", 8, 2, 0, 1, 0.05, -0.05, 0, -9999, values);
        try (var source = RasterReader.open(path)) {
            var target = RasterGrid.of(1, 1, 0.3, 1, 0.1, -0.1, keys(2056, 0, 0));
            assertEquals(15, RasterOperations.align(source, target, MAX, CrsCatalog.load())
                    .readBands(0, 0, 1, 1).value(0));
        }
    }

    @Test
    void clipsRepresentableEdgesWithoutCentresAndRejectsLossyPointPublication() throws IOException {
        Path path = doubles("large-origin.tif", 4, 1, 1e16, 1, 1, -1, 0, -9999, 2, 4, 6, 8);
        try (var source = RasterReader.open(path)) {
            assertThrows(IllegalArgumentException.class, () -> RasterGrid.from(source.metadata()));
            var clipped = RasterOperations.clip(source, new RasterGrid.Window(2, 0, 2, 1));
            assertArrayEquals(new double[]{6, 8}, clipped.readBands(0, 0, 2, 1).doubles());
            assertEquals(1e16 + 2, clipped.metadata().geoReference().orElseThrow().west());
            Path output = dir.resolve("precise-area.tif");
            clipped.write(output, RasterWriter.Options.DEFAULT);
            try (var stored = RasterReader.open(output)) {
                assertEquals(1e16 + 2, stored.metadata().geoReference().orElseThrow().west());
            }
        }

        var fixture = new ClassicTiffFixture(ByteOrder.LITTLE_ENDIAN, 4, 1);
        Path point = fixture.strips(1, fixture.floats(2, 4, 6, 8)).doubles(33550, 6, 1, 0)
                .doubles(33922, 0, 0, 0, 1e16 + 4, 0.5, 0)
                .shorts(34735, 1, 1, 0, 3, 1024, 0, 1, 1, 1025, 0, 1, 2, 3072, 0, 1, 2056)
                .write(dir.resolve("large-point.tif"));
        try (var source = RasterReader.open(point)) {
            var clipped = RasterOperations.clip(source, new RasterGrid.Window(1, 0, 2, 1));
            assertArrayEquals(new float[]{4, 6}, clipped.readBands(0, 0, 2, 1).floats());
            assertEquals(1e16 + 6, clipped.metadata().geoReference().orElseThrow().west());
            Path output = dir.resolve("unrepresentable-point.tif");
            assertTrue(assertThrows(IOException.class, () -> clipped.write(output, RasterWriter.Options.DEFAULT))
                    .getMessage().contains("PixelIsPoint tiepoint"));
            assertFalse(java.nio.file.Files.exists(output));
        }
    }

    private Path doubles(String file, int width, int height, double west, double north, double dx, double dy,
            int vertical, double noData, double... values) throws IOException {
        var bytes = ByteBuffer.allocate(values.length * Double.BYTES).order(ByteOrder.LITTLE_ENDIAN);
        bytes.asDoubleBuffer().put(values);
        return new ClassicTiffFixture(ByteOrder.LITTLE_ENDIAN, width, height)
                .shorts(258, 64).strips(height, bytes.array()).doubles(33550, dx, -dy, 0)
                .doubles(33922, 0, 0, 0, west, north, 0)
                .shorts(34735, directory(2056, vertical, 0))
                .ascii(42113, Double.toString(noData)).write(dir.resolve(file));
    }

    private static GeoKeys keys(int epsg, int vertical, int units) throws IOException {
        int[] values = directory(epsg, vertical, units);
        short[] raw = new short[values.length];
        for (int i = 0; i < values.length; i++) raw[i] = (short) values[i];
        return GeoKeys.of(raw, new double[0], "");
    }

    private static int[] directory(int epsg, int vertical, int units) {
        return new int[]{1, 1, 0, 4, 1024, 0, 1, 1, 3072, 0, 1, epsg,
                3076, 0, 1, units, 4096, 0, 1, vertical};
    }
}
