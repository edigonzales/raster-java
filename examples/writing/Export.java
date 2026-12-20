import ch.so.agi.raster.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;

public class Export {
    public static void main(String[] args) throws IOException {
        run(Path.of("build"));
    }

    static void run(Path dir) throws IOException {
        try (var source = RasterReader.open(dir.resolve("heights.tif"))) {
            // tag::mask[]
            var grid = RasterGrid.from(source.metadata());
            var metadata = RasterMetadata.numeric(grid, SampleType.UInt8, OptionalDouble.empty(),
                    List.of(RasterMetadata.BandMetadata.EMPTY));
            var layout = new RasterWriter.Options(RasterWriter.Container.AUTO, false,
                    TiffCompression.DEFLATE, 1, 16, 16, RasterWriter.Overview.NEAREST, false);
            Path validity = dir.resolve("validity.tif");
            RasterWriter.write(validity, metadata, layout.withSparse(), (x, y, w, h) -> {
                var tile = new RasterSamples(SampleType.UInt8, w * h);
                for (int i = 0; i < tile.size(); i++) {
                    if (x + i % w >= 32) tile.bytes()[i] = 1;
                }
                return tile;
            });
            try (var mask = RasterReader.open(validity)) {
                RasterOperations.withMask(source, mask).write(dir.resolve("masked.tif"), layout);
            }
            // end::mask[]

            // tag::compress[]
            for (var profile : RasterCompression.Profile.values()) {
                var options = RasterCompression.select(source, profile);
                Path result = dir.resolve(profile.name().toLowerCase(Locale.ROOT) + ".tif");
                RasterWriter.write(result, source, options);
                System.out.println(profile + " " + options + " bytes " + Files.size(result));
            }
            // end::compress[]

            // tag::jpeg[]
            var rgb = new RasterMetadata(70, 38, SampleType.UInt8, 2, RasterMetadata.Alpha.NONE,
                    grid.geoKeys(), RasterMetadata.RasterType.PixelIsArea, Optional.of(grid.reference()),
                    OptionalDouble.empty(), Collections.nCopies(3, RasterMetadata.BandMetadata.EMPTY));
            Path original = dir.resolve("rgb.tif");
            RasterWriter.write(original, rgb, layout, (x, y, w, h) -> {
                var tile = new RasterSamples(SampleType.UInt8, 3 * w * h);
                for (int i = 0; i < w * h; i++) {
                    tile.bytes()[3 * i] = (byte) (3 * (x + i % w));
                    tile.bytes()[3 * i + 1] = (byte) (6 * (y + i / w));
                    tile.bytes()[3 * i + 2] = 100;
                }
                return tile;
            });
            try (var photo = RasterReader.open(original)) {
                var jpeg = new RasterWriter.Options(RasterWriter.Container.AUTO, false,
                        TiffCompression.JPEG, 1, 16, 16, RasterWriter.Overview.NEAREST, false, 0, 85);
                RasterWriter.write(dir.resolve("photo.tif"), photo, jpeg);
            }
            // end::jpeg[]
        }
    }
}
