package ch.so.agi.raster;

import java.io.IOException;
import java.nio.file.Path;

public final class RasterCli {
    private static final String USAGE = """
            Usage:
              raster info <file>
              raster sample <file> --col <column> --row <row> [--band <index>]
              raster stats <file> --window <column>,<row>,<width>,<height> [--band <index>]
            Band indices are zero-based and default to 0.""";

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
                int band = band(args, 6);
                require(args[2].equals("--col") && args[4].equals("--row"));
                int col = Integer.parseInt(args[3]);
                int row = Integer.parseInt(args[5]);
                try (var reader = RasterReader.open(path)) {
                    var samples = reader.readBand(band, col, row, 1, 1);
                    yield formatSample(samples.type(), samples.value(0));
                }
            }
            case "stats" -> {
                int band = band(args, 4);
                require(args[2].equals("--window"));
                String[] parts = args[3].split(",", -1);
                require(parts.length == 4);
                int col = Integer.parseInt(parts[0]);
                int row = Integer.parseInt(parts[1]);
                int width = Integer.parseInt(parts[2]);
                int height = Integer.parseInt(parts[3]);
                try (var reader = RasterReader.open(path)) {
                    yield stats(reader.readBand(band, col, row, width, height));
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

    private static int band(String[] args, int start) {
        if (args.length == start) return 0;
        require(args.length == start + 2 && args[start].equals("--band"));
        return Integer.parseInt(args[start + 1]);
    }

    private static String info(RasterMetadata metadata) {
        var info = new StringBuilder();
        info.append("size=").append(metadata.width()).append(',').append(metadata.height()).append('\n');
        info.append("bands=").append(metadata.bandCount()).append('\n');
        info.append("sampleType=").append(metadata.sampleType()).append('\n');
        info.append("byteOrder=").append(metadata.byteOrder()).append('\n');
        info.append("container=").append(metadata.bigTiff() ? "BigTIFF" : "Classic TIFF").append('\n');
        info.append("compression=").append(metadata.compression()).append('\n');
        info.append("predictor=").append(metadata.predictor()).append('\n');
        info.append("planarConfiguration=").append(metadata.planarConfiguration()).append('\n');
        info.append("photometricInterpretation=").append(metadata.photometricInterpretation()).append('\n');
        info.append("alpha=").append(metadata.alpha()).append('\n');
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

    private static String formatSample(SampleType type, double value) {
        if (type == SampleType.Float32) return Float.toString((float) value);
        if (type == SampleType.Float64 || Double.isNaN(value)) return Double.toString(value);
        return Long.toString((long) value);
    }

    private static String stats(RasterSamples values) {
        if (values.type() == SampleType.Float32) {
            return stats(values.floats());
        }
        int count = 0;
        double sum = 0;
        double min = Double.POSITIVE_INFINITY;
        double max = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < values.size(); i++) {
            double value = values.value(i);
            if (!Double.isNaN(value)) {
                count++;
                sum += value;
                min = Math.min(min, value);
                max = Math.max(max, value);
            }
        }
        double mean = count == 0 ? Double.NaN : sum / count;
        if (min == Double.NEGATIVE_INFINITY) {
            mean = max == Double.POSITIVE_INFINITY ? Double.NaN : Double.NEGATIVE_INFINITY;
        } else if (max == Double.POSITIVE_INFINITY) {
            mean = Double.POSITIVE_INFINITY;
        } else if (!Double.isFinite(sum)) {
            double scale = Math.max(Math.abs(min), Math.abs(max));
            double scaledSum = 0;
            for (int i = 0; i < values.size(); i++) {
                double value = values.value(i);
                if (!Double.isNaN(value)) scaledSum += value / scale;
            }
            mean = (scaledSum / count) * scale;
        }
        return statsResult(values.type(), values.size(), count, min, max, mean);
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
        return statsResult(SampleType.Float32, values.length, count, min, max, sum / count);
    }

    private static String statsResult(SampleType type, int size, int count, double min, double max, double mean) {
        return "samples=" + size + "\nnan=" + (size - count)
                + "\nmin=" + formatSample(type, count == 0 ? Double.NaN : min)
                + "\nmax=" + formatSample(type, count == 0 ? Double.NaN : max)
                + "\nmean=" + mean;
    }
}
