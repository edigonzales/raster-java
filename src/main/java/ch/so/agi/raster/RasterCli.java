package ch.so.agi.raster;

import java.io.IOException;
import java.nio.file.Path;

public final class RasterCli {
    private static final String USAGE = """
            Usage:
              raster info <file>
              raster sample <file> --col <column> --row <row>
              raster stats <file> --window <column>,<row>,<width>,<height>""";

    private RasterCli() {}

    public static void main(String[] args) {
        if (args.length == 1 && args[0].equals("--help")) {
            System.out.println(USAGE);
            return;
        }
        try {
            System.out.println(run(args));
        } catch (IOException | IllegalArgumentException failure) {
            System.err.println("raster: " + failure.getMessage());
            System.exit(1);
        }
    }

    private static String run(String[] args) throws IOException {
        if (args.length < 2) {
            throw new IllegalArgumentException(USAGE);
        }
        Path path = Path.of(args[1]);
        return switch (args[0]) {
            case "info" -> {
                require(args.length == 2);
                try (var reader = RasterReader.open(path)) {
                    yield info(reader.metadata());
                }
            }
            case "sample" -> {
                require(args.length == 6 && args[2].equals("--col") && args[4].equals("--row"));
                int col = Integer.parseInt(args[3]);
                int row = Integer.parseInt(args[5]);
                try (var reader = RasterReader.open(path)) {
                    yield Float.toString(reader.readFloat(col, row, 1, 1)[0]);
                }
            }
            case "stats" -> {
                require(args.length == 4 && args[2].equals("--window"));
                String[] parts = args[3].split(",", -1);
                require(parts.length == 4);
                int col = Integer.parseInt(parts[0]);
                int row = Integer.parseInt(parts[1]);
                int width = Integer.parseInt(parts[2]);
                int height = Integer.parseInt(parts[3]);
                try (var reader = RasterReader.open(path)) {
                    yield stats(reader.readFloat(col, row, width, height));
                }
            }
            default -> throw new IllegalArgumentException(USAGE);
        };
    }

    private static void require(boolean valid) {
        if (!valid) {
            throw new IllegalArgumentException(USAGE);
        }
    }

    private static String info(RasterMetadata metadata) {
        var info = new StringBuilder();
        info.append("size=").append(metadata.width()).append(',').append(metadata.height()).append('\n');
        info.append("bands=").append(metadata.bandCount()).append('\n');
        info.append("sampleType=").append(metadata.sampleType()).append('\n');
        info.append("byteOrder=").append(metadata.byteOrder()).append('\n');
        info.append("compression=").append(metadata.compression()).append('\n');
        info.append("predictor=").append(metadata.predictor()).append('\n');
        info.append("layout=").append(metadata.tiled() ? "tiles" : "strips").append('\n');
        info.append("block=").append(metadata.blockWidth()).append(',').append(metadata.blockHeight()).append('\n');
        info.append("epsg=").append(metadata.horizontalEpsg().isPresent()
                ? Integer.toString(metadata.horizontalEpsg().getAsInt()) : "absent").append('\n');
        info.append("noData=").append(metadata.noData().isPresent()
                ? Double.toString(metadata.noData().getAsDouble()) : "absent").append('\n');
        info.append("georeferenced=").append(metadata.geoReference().isPresent());
        metadata.geoReference().ifPresent(geo -> {
            info.append("\nrasterType=PixelIsArea");
            info.append("\norigin=").append(geo.west()).append(',').append(geo.north());
            info.append("\nstep=").append(geo.stepX()).append(',').append(geo.stepY());
            info.append("\nextent=").append(geo.west()).append(',').append(geo.south())
                    .append(',').append(geo.east()).append(',').append(geo.north());
        });
        return info.toString();
    }

    private static String stats(float[] values) {
        int count = 0;
        double sum = 0;
        float min = Float.POSITIVE_INFINITY;
        float max = Float.NEGATIVE_INFINITY;
        for (float value : values) {
            if (!Float.isNaN(value)) {
                count++;
                sum += value;
                min = Math.min(min, value);
                max = Math.max(max, value);
            }
        }
        return "samples=" + values.length + "\nnan=" + (values.length - count)
                + "\nmin=" + (count == 0 ? Float.NaN : min)
                + "\nmax=" + (count == 0 ? Float.NaN : max)
                + "\nmean=" + (count == 0 ? Double.NaN : sum / count);
    }
}
