import ch.so.agi.raster.*;
import java.io.IOException;
import java.nio.file.Path;

public class Windows {
    public static void main(String[] args) throws IOException {
        run(Path.of("build"));
    }

    static void run(Path dir) throws IOException {
        try (var reader = RasterReader.open(dir.resolve("heights.tif"))) {
            // tag::windows[]
            var samples = reader.readBands(2, 2, 2, 2);
            double sum = 0;
            for (int i = 0; i < samples.size(); i += 2) sum += samples.value(i);
            System.out.println("Mean height (m) " + sum / 4);
            var first = reader.overviewMetadata(0);
            var reduced = reader.readOverviewBand(0, 0, 0, 0, first.width(), first.height());
            System.out.println("Reduced height (m) " + reduced.value(first.width() + 1));
            // end::windows[]
        }
    }
}
