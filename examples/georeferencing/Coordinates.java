import ch.so.agi.raster.*;
import ch.so.agi.crs.CrsCatalog;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public class Coordinates {
    public static void main(String[] args) throws IOException {
        run();
    }

    static void run() throws IOException {
        // tag::coordinates[]
        try (var reader = RasterReader.open(Path.of("examples/fixtures/solothurn.tif"))) {
            var grid = RasterGrid.from(reader.metadata());
            var crs = CrsCatalog.load().resolve(reader.metadata().horizontalEpsg().orElseThrow()).orElseThrow();
            var wkt = Files.readString(Path.of("examples/fixtures/lv95.wkt"));
            var check = CrsCatalog.load().compare(reader.metadata().geoKeys(), wkt);
            System.out.println(check.horizontal() + " " + check.vertical());
            double x = grid.centerX(145), y = grid.centerY(121);
            double z = RasterOperations.sample(reader, 0, x, y).orElseThrow();
            System.out.println(crs.epsg() + " " + x + " " + y + " " + z);
        }
        // end::coordinates[]
    }
}
