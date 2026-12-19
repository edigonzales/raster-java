import ch.so.agi.crs.CrsCatalog;
import ch.so.agi.raster.RasterGrid;
import ch.so.agi.raster.RasterMetadata;
import ch.so.agi.raster.RasterOperations;
import ch.so.agi.raster.RasterReader;
import ch.so.agi.raster.RasterSamples;
import ch.so.agi.raster.RasterWriter;
import ch.so.agi.raster.SampleType;
import ch.so.agi.raster.TiffCompression;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.OptionalDouble;

/** Standalone consumer of the distributable JAR, run with Java 21. */
class ReadRaster {
    public static void main(String[] args) throws Exception {
        if (Runtime.version().feature() != 21) {
            throw new IllegalStateException("Java 21 required, got " + Runtime.version());
        }
        if (operation(args)) return;
        if (args[0].equals("--write")) {
            boolean cog = Boolean.parseBoolean(args[6]);
            var options = new RasterWriter.Options(RasterWriter.Container.valueOf(args[3]), cog,
                    TiffCompression.valueOf(args[4]), Integer.parseInt(args[5]), Integer.parseInt(args[8]),
                    Integer.parseInt(args[9]), RasterWriter.Overview.valueOf(args[7]), false,
                    args.length > 10 ? Integer.parseInt(args[10]) : (args[4].equals("ZSTD") ? 3 : 0));
            try (var reader = open(args[1])) {
                RasterWriter.write(Path.of(args[2]), reader, options);
            }
            return;
        }
        if (args[0].equals("--write-large")) {
            writeLarge(Path.of(args[1]), RasterWriter.Container.valueOf(args[2]));
            return;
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

    private static boolean operation(String[] args) throws IOException {
        switch (args[0]) {
            case "--calc" -> {
                try (var a = open(args[2]); var b = open(args[3])) {
                    RasterOperations.calc(args[4], java.util.Map.of("DOM", a, "DTM", b))
                            .write(Path.of(args[1]), operationOptions());
                }
            }
            case "--mosaic" -> RasterOperations.mosaic(List.of(Path.of(args[2]), Path.of(args[3])),
                    Path.of(args[1]), operationOptions(), OptionalDouble.of(-42), 3);
            case "--sample-world" -> {
                try (var reader = open(args[1])) {
                    double x = Double.parseDouble(args[2]), y = Double.parseDouble(args[3]);
                    var value = RasterOperations.sample(reader, 0, x, y, CrsCatalog.load(),
                            Files.readString(Path.of(args[4])));
                    System.out.println(value.isPresent() ? Double.toString(value.getAsDouble()) : "invalid");
                }
            }
            case "--clip-window", "--clip-bounds" -> {
                try (var reader = open(args[1])) {
                    var result = args[0].equals("--clip-window")
                            ? RasterOperations.clip(reader, new RasterGrid.Window(Integer.parseInt(args[3]),
                                    Integer.parseInt(args[4]), Integer.parseInt(args[5]), Integer.parseInt(args[6])))
                            : RasterOperations.clip(reader, new RasterGrid.Bounds(Double.parseDouble(args[3]),
                                    Double.parseDouble(args[4]), Double.parseDouble(args[5]), Double.parseDouble(args[6])));
                    result.write(Path.of(args[2]), operationOptions());
                }
            }
            case "--align" -> {
                try (var source = open(args[1]); var reference = open(args[2])) {
                    var method = RasterOperations.Resampling.valueOf(args[4]);
                    var noData = args.length > 5 ? OptionalDouble.of(Double.parseDouble(args[5]))
                            : OptionalDouble.empty();
                    var result = RasterOperations.align(source, RasterGrid.from(reference.metadata()), method,
                            CrsCatalog.load(), noData);
                    result.write(Path.of(args[3]), operationOptions());
                }
            }
            default -> { return false; }
        }
        return true;
    }

    private static RasterWriter.Options operationOptions() {
        return new RasterWriter.Options(RasterWriter.Container.AUTO, true, TiffCompression.DEFLATE, 1, 16, 16,
                RasterWriter.Overview.NEAREST, false);
    }

    private static void writeLarge(Path target, RasterWriter.Container container) throws IOException {
        int width = 65536, height = 65537, tile = 1024;
        var metadata = RasterMetadata.numeric(width, height, SampleType.UInt8, OptionalDouble.empty(),
                List.of(RasterMetadata.BandMetadata.EMPTY));
        var regular = new RasterSamples(SampleType.UInt8, tile * tile);
        var last = new RasterSamples(SampleType.UInt8, tile);
        last.bytes()[tile - 1] = (byte) 231;
        var options = new RasterWriter.Options(container, false, TiffCompression.NONE, 1, tile, tile,
                RasterWriter.Overview.NEAREST, false);
        RasterWriter.write(target, metadata, options, (x, y, w, h) -> h == tile ? regular : last);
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
