import ch.so.agi.raster.CrsCatalog;
import ch.so.agi.raster.RasterReader;
import ch.so.agi.raster.RasterSamples;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;

/** Standalone consumer of the distributable JAR, run with Java 21. */
class ReadRaster {
    public static void main(String[] args) throws Exception {
        if (Runtime.version().feature() != 21) {
            throw new IllegalStateException("Java 21 required, got " + Runtime.version());
        }
        if (args.length == 3 && args[0].equals("--crs")) {
            try (var reader = RasterReader.open(Path.of(args[1]))) {
                var comparison = CrsCatalog.load().compare(reader.metadata().geoKeys(),
                        Files.readString(Path.of(args[2])));
                System.out.println(comparison.horizontal() + "," + comparison.vertical());
            }
            return;
        }
        try (var reader = open(args[0]);
                var output = new DataOutputStream(System.out)) {
            int col = Integer.parseInt(args[1]);
            int row = Integer.parseInt(args[2]);
            int width = Integer.parseInt(args[3]);
            int height = Integer.parseInt(args[4]);
            int overview = args.length == 6 ? Integer.parseInt(args[5]) : -1;
            int bands = (overview < 0 ? reader.metadata() : reader.overviewMetadata(overview)).bandCount();
            RasterSamples all = overview < 0 ? reader.readBands(col, row, width, height)
                    : reader.readOverview(overview, col, row, width, height);
            for (int band = 0; band < bands; band++) {
                RasterSamples single = overview < 0 ? reader.readBand(band, col, row, width, height)
                        : reader.readOverviewBand(overview, band, col, row, width, height);
                for (int pixel = 0; pixel < single.size(); pixel++) {
                    if (bits(all, pixel * bands + band) != bits(single, pixel)) {
                        throw new AssertionError("Band reads differ at band " + band + ", pixel " + pixel);
                    }
                }
            }
            writeSamples(output, all);
        }
    }

    private static RasterReader open(String source) throws IOException {
        if (source.startsWith("http://") || source.startsWith("https://")) {
            return RasterReader.open(URI.create(source));
        }
        return RasterReader.open(Path.of(source));
    }

    private static void writeSamples(DataOutputStream output, RasterSamples samples) throws IOException {
        for (int i = 0; i < samples.size(); i++) {
            long bits = bits(samples, i);
            switch (samples.type().bytes()) {
                case 1 -> output.writeByte((int) bits);
                case 2 -> output.writeShort((int) bits);
                case 4 -> output.writeInt((int) bits);
                case 8 -> output.writeLong(bits);
                default -> throw new AssertionError();
            }
        }
    }

    private static long bits(RasterSamples samples, int index) {
        return switch (samples.type()) {
            case UInt8, Int8 -> samples.bytes()[index];
            case UInt16, Int16 -> samples.shorts()[index];
            case UInt32, Int32 -> samples.ints()[index];
            case Float32 -> Float.floatToRawIntBits(samples.floats()[index]);
            case Float64 -> Double.doubleToRawLongBits(samples.doubles()[index]);
        };
    }
}
