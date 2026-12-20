import ch.so.agi.raster.*;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;

public class LocalRaster {
    public static void main(String[] args) throws IOException {
        run(Path.of("build"));
    }

    static void run(Path dir) throws IOException {
        try (var dem = RasterReader.open(Path.of("examples/fixtures/solothurn.tif"))) {
            var options = RasterWriter.Options.DEFAULT;
            // tag::calc[]
            var inputs = Map.of("A", dem);
            var low = RasterOperations.calc("A < 450", inputs);
            low.write(dir.resolve("low.tif"), options);
            var gaps = RasterOperations.calc("if(A < 450, nodata(), A)", inputs);
            gaps.write(dir.resolve("gaps.tif"), options);
            var filled = RasterOperations.calc("fillNoData(A,4)", Map.of("A", gaps));
            filled.write(dir.resolve("filled.tif"), options);
            RasterOperations.calc("B - A", Map.of("A", dem, "B", filled))
                    .write(dir.resolve("change.tif"), options);
            // end::calc[]

            // tag::focal[]
            for (String function : new String[]{"focalMin", "focalMax", "focalRange", "focalSum",
                    "focalCount", "focalMean", "focalMedian", "focalStdDev", "erode", "dilate"}) {
                RasterOperations.calc(function + "(A,4)", inputs)
                        .write(dir.resolve(function + ".tif"), options);
            }
            // end::focal[]

            // tag::smooth[]
            var smooth = RasterOperations.calc("gaussian(A,4,2)", inputs);
            smooth.write(dir.resolve("smooth.tif"), options);
            var derivative = RasterOperations.calc("convolve(A,K)", Map.of("A", smooth),
                    Map.of("K", new double[][]{{0.5, 0, -0.5}}));
            derivative.write(dir.resolve("dx.tif"), options);
            // end::smooth[]
        }
    }
}
