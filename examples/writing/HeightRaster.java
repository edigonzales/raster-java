import ch.so.agi.crs.CrsCatalog;
import ch.so.agi.crs.GeoKeys;
import ch.so.agi.raster.*;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;

public class HeightRaster {
    public static void main(String[] args) throws IOException {
        run(Path.of("build"));
    }

    static void run(Path dir) throws IOException {
        // tag::create[]
        var keys = GeoKeys.projected(2056, OptionalInt.of(5728));
        var grid = RasterGrid.of(70, 38, 2600000, 1200000, 1, -1, keys);
        var bands = List.of(
                new RasterMetadata.BandMetadata(Optional.of("height"), OptionalDouble.empty(),
                        OptionalDouble.empty(), Optional.of("m"), Optional.empty()),
                new RasterMetadata.BandMetadata(Optional.of("count"), OptionalDouble.empty(),
                        OptionalDouble.empty(), Optional.of("1"), Optional.empty()));
        var data = RasterMetadata.numeric(grid, SampleType.Float64, OptionalDouble.of(-9999), bands);
        var cog = new RasterWriter.Options(RasterWriter.Container.AUTO, true, TiffCompression.ZSTD,
                3, 16, 16, RasterWriter.Overview.NEAREST, false);
        Path file = dir.resolve("heights.tif");
        RasterWriter.write(file, data, cog, (x, y, w, h) -> {
            var tile = new RasterSamples(data.sampleType(), w * h * data.bandCount());
            double[] values = tile.doubles();
            for (int j = 0; j < h; j++) {
                for (int i = 0; i < w; i++) {
                    int col = x + i, row = y + j, k = 2 * (j * w + i);
                    boolean missing = col < 2 && row < 2;
                    values[k] = missing ? -9999 : 600.25 + col + 2 * row;
                    values[k + 1] = missing ? -9999 : 1 + col % 4;
                }
            }
            return tile;
        });

        // end::create[]

        var catalog = CrsCatalog.load();
        try (var dem = RasterReader.open(file)) {
            int epsg = dem.metadata().horizontalEpsg().orElseThrow();
            double z = RasterOperations.sample(dem, 0, grid.centerX(2), grid.centerY(2)).orElseThrow();
            if (catalog.resolve(epsg).orElseThrow().epsg() != 2056 || z != 606.25) {
                throw new IOException("Unexpected CRS or height");
            }
            // tag::align[]
            var clip = RasterOperations.clip(dem, new RasterGrid.Window(2, 2, 66, 34));
            var target = RasterGrid.of(33, 17, 2600002, 1199998, 2, -2, keys);
            var maxima = RasterOperations.align(clip, target, RasterOperations.Resampling.MAX, catalog);
            maxima.write(dir.resolve("maxima.tif"), cog);
            for (var method : List.of(RasterOperations.Resampling.NEAREST, RasterOperations.Resampling.BILINEAR)) {
                RasterOperations.align(clip, target, method, catalog)
                        .write(dir.resolve(method.name().toLowerCase(Locale.ROOT) + ".tif"), cog);
            }
            clip.write(dir.resolve("clip.tif"), cog);
            // end::align[]
        }
    }
}
