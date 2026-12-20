import ch.so.agi.raster.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.List;

public class Join {
    public static void main(String[] args) throws IOException {
        run(Path.of("build"));
    }

    static void run(Path dir) throws IOException {
        // tag::join[]
        Path tiles = Files.createDirectory(dir.resolve("tiles"));
        var inputs = List.of(tiles.resolve("a.tif"), tiles.resolve("b.tif"));
        var options = RasterWriter.Options.DEFAULT;
        try (var source = RasterReader.open(dir.resolve("heights.tif"))) {
            RasterOperations.clip(source, new RasterGrid.Window(0, 0, 35, 38)).write(inputs.get(0), options);
            RasterOperations.clip(source, new RasterGrid.Window(35, 0, 35, 38)).write(inputs.get(1), options);
        }
        RasterOperations.mosaic(inputs, dir.resolve("joined.tif"), options);
        // end::join[]

        // tag::index[]
        Path index = dir.resolve("area.ridx");
        try (var mosaic = RasterMosaic.open(inputs)) {
            mosaic.writeIndex(index, false);
        }
        try (var mosaic = RasterMosaic.open(index)) {
            var pair = mosaic.readBand(0, 34, 0, 2, 1);
            System.out.println(pair.value(0) + " " + pair.value(1));
            var cut = RasterOperations.clip(mosaic, new RasterGrid.Window(20, 0, 30, 38));
            cut.write(dir.resolve("seam.tif"), options);
        }
        // end::index[]
    }
}
