package ch.so.agi.raster;

import ch.so.agi.crs.CrsCatalog;
import ch.so.agi.crs.GeoKeys;
import ch.so.agi.raster.RasterCompression.Profile;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.MathContext;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.TreeMap;

final class RasterCli {
    private static final String USAGE = """
            Usage:
              raster index <directory> <output.ridx> [--replace]
              raster compression <file-or-url> [--profile fast|size|balanced|read|cloud] [--cog] [--sparse]
              raster info <file-or-url> [--overview <index>]
              raster sample <file-or-url> --col <column> --row <row> [--band <index>] [--overview <index>]
              raster stats <file-or-url> --window <column>,<row>,<width>,<height> [--valid-only] [--band <index>] [--overview <index>]
              raster crs <EPSG-code> [--catalog <file>]
              raster compare-crs <file> --wkt <file> [--catalog <file>]
              raster translate <file-or-url> <output> [--threads <count>] [--cog] [--replace] [--format auto|classic|bigtiff]
                [--compression auto|none|deflate|lzw|zstd|jpeg] [--profile fast|size|balanced|read|cloud] [--predictor 1|2|3] [--tile <width>,<height>]
                [--sparse] [--mask <file-or-url>] [--zstd-level 1|2|3] [--jpeg-quality 1..100] [--overview nearest|average]
              raster sample-world <file-or-url> --xy <x>,<y> [--band <index>] [--wkt <file>]
              raster clip <file-or-url> <output> --window <col>,<row>,<width>,<height> [writer options]
              raster clip <file-or-url> <output> --bounds <west>,<south>,<east>,<north> [writer options]
              raster calc <output> <formula> <name>=<file-or-url>... [--kernel K=a,b,c/d,e,f/g,h,i] [--threads <count>] [writer options]
              raster mosaic <output> <file>... [--nodata <value>] [--threads <count>] [writer options]
              raster align <file-or-url> <grid-file-or-url> <output> <nearest|bilinear|max>
                [--nodata <value>] [writer options]
            Band and overview indices are zero-based. Omit --overview for full resolution.""";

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
        if (args[0].equals("crs")) {
            String code = args[1].replaceFirst("(?i)^EPSG:", "");
            var definition = catalogue(args, 2).resolve(Integer.parseInt(code));
            return definition.map(crs -> "epsg=" + crs.epsg() + "\nname=" + line(crs.name())
                    + "\nkind=" + crs.kind() + "\nunit=" + crs.unit() + "\naxes=" + String.join(",", crs.axes()))
                    .orElse("epsg=unknown");
        }
        return switch (args[0]) {
            case "index" -> {
                require(args.length == 3 || args.length == 4 && args[3].equals("--replace"));
                require(args[2].toLowerCase(Locale.ROOT).endsWith(".ridx"));
                var root = Path.of(args[1]);
                require(Files.isDirectory(root));
                try (var stream = Files.walk(root)) {
                    var files = stream.filter(Files::isRegularFile).filter(p -> {
                        var name = p.toString().toLowerCase(Locale.ROOT);
                        return name.endsWith(".tif") || name.endsWith(".tiff");
                    }).sorted(java.util.Comparator.comparing(Path::toString)).toList();
                    try (var mosaic = RasterMosaic.open(files)) {
                        mosaic.writeIndex(Path.of(args[2]), args.length == 4);
                    }
                } catch (java.io.UncheckedIOException e) {
                    throw e.getCause();
                }
                yield "written=" + args[2];
            }
            case "compression" -> {
                var options = writeOptions(args, 2);
                try (var source = open(args[1])) {
                    var report = new StringBuilder();
                    int rank = 0;
                    for (var candidate : RasterCompression.compare(source, options.writer, options.profile)) {
                        var o = candidate.options();
                        report.append("rank.").append(++rank).append('=').append(o.compression())
                                .append(',').append(o.zstdLevel()).append(',').append(o.predictor())
                                .append(',').append(o.tileWidth()).append(',').append(candidate.samples())
                                .append(',').append(candidate.estimatedBytes()).append(',').append(candidate.score())
                                .append('\n');
                    }
                    yield report.toString().stripTrailing();
                }
            }
            case "info" -> {
                var selection = selection(args, 2, false);
                try (var source = open(args[1])) {
                    if (!(source instanceof RasterReader reader)) {
                        require(selection.overview < 0);
                        yield info(source.metadata(), null) + "\nhasMask=" + source.hasMask();
                    }
                    if (selection.overview >= 0) {
                        yield info(reader.overviewMetadata(selection.overview), reader.overviewStorage(selection.overview))
                                + "\nhasMask=" + reader.hasMask();
                    }
                    var result = new StringBuilder(info(reader.metadata(), reader.storage()));
                    result.append("\nhasMask=").append(reader.hasMask());
                    var overviews = reader.overviews();
                    result.append("\noverviewCount=").append(overviews.size());
                    for (int i = 0; i < overviews.size(); i++) {
                        var overview = overviews.get(i);
                        result.append("\noverview.").append(i).append('=')
                                .append(overview.width()).append(',').append(overview.height());
                    }
                    yield result.toString();
                }
            }
            case "sample" -> {
                var selection = selection(args, 6, true);
                require(args[2].equals("--col") && args[4].equals("--row"));
                int col = Integer.parseInt(args[3]);
                int row = Integer.parseInt(args[5]);
                try (var reader = open(args[1])) {
                    var samples = selection.read(reader, col, row, 1, 1);
                    yield formatSample(samples.type(), samples.value(0));
                }
            }
            case "stats" -> {
                require(args.length >= 4);
                boolean valid = Arrays.asList(args).subList(4, args.length).contains("--valid-only");
                var selection = selection(valid ? Arrays.stream(args).filter(a -> !a.equals("--valid-only"))
                        .toArray(String[]::new) : args, 4, true);
                require(args[2].equals("--window"));
                String[] parts = args[3].split(",", -1);
                require(parts.length == 4);
                int col = Integer.parseInt(parts[0]);
                int row = Integer.parseInt(parts[1]);
                int width = Integer.parseInt(parts[2]);
                int height = Integer.parseInt(parts[3]);
                try (var reader = open(args[1])) {
                    yield stats(reader, selection, new RasterGrid.Window(col, row, width, height), valid, false);
                }
            }
            case "compare-crs" -> {
                require(args.length >= 4 && args[2].equals("--wkt"));
                try (var reader = open(args[1])) {
                    var comparison = catalogue(args, 4).compare(reader.metadata().geoKeys(),
                            Files.readString(Path.of(args[3])));
                    yield "horizontal=" + comparison.horizontal() + "\nvertical=" + comparison.vertical();
                }
            }
            case "translate" -> {
                require(args.length >= 3);
                var options = writeOptions(args, 3);
                try (var reader = open(args[1])) {
                    options.write(Path.of(args[2]), reader);
                }
                yield "written=" + args[2];
            }
            case "sample-world" -> sampleWorld(args);
            case "clip" -> clip(args);
            case "align" -> align(args);
            case "calc" -> calc(args);
            case "mosaic" -> mosaic(args);
            default -> throw new IllegalArgumentException(USAGE);
        };
    }

    private static RasterSource open(String location) throws IOException {
        if (location.regionMatches(true, 0, "http://", 0, 7) || location.regionMatches(true, 0, "https://", 0, 8)) {
            return RasterReader.open(URI.create(location));
        }
        if (location.toLowerCase(Locale.ROOT).endsWith(".ridx")) return RasterMosaic.open(Path.of(location));
        return RasterReader.open(Path.of(location));
    }

    private static String sampleWorld(String[] args) throws IOException {
        require(args.length >= 4 && args.length % 2 == 0 && args[2].equals("--xy"));
        String[] xy = parts(args[3], 2);
        double x = Double.parseDouble(xy[0]), y = Double.parseDouble(xy[1]);
        int band = 0;
        boolean bandGiven = false;
        Path wkt = null;
        for (int i = 4; i < args.length; i += 2) {
            if (args[i].equals("--band") && !bandGiven) {
                band = Integer.parseInt(args[i + 1]);
                bandGiven = true;
            } else {
                require(args[i].equals("--wkt") && wkt == null);
                wkt = Path.of(args[i + 1]);
            }
        }
        try (var reader = open(args[1])) {
            var value = wkt == null ? RasterOperations.sample(reader, band, x, y)
                    : RasterOperations.sample(reader, band, x, y, CrsCatalog.load(), Files.readString(wkt));
            return value.isPresent() ? formatSample(reader.metadata().sampleType(), value.getAsDouble()) : "invalid";
        }
    }

    private static String clip(String[] args) throws IOException {
        require(args.length >= 5);
        String[] parts = parts(args[4], 4);
        var options = writeOptions(args, 5);
        try (var reader = open(args[1])) {
            var result = switch (args[3]) {
                case "--window" -> RasterOperations.clip(reader, new RasterGrid.Window(
                        Integer.parseInt(parts[0]), Integer.parseInt(parts[1]),
                        Integer.parseInt(parts[2]), Integer.parseInt(parts[3])));
                case "--bounds" -> RasterOperations.clip(reader, new RasterGrid.Bounds(
                        Double.parseDouble(parts[0]), Double.parseDouble(parts[1]),
                        Double.parseDouble(parts[2]), Double.parseDouble(parts[3])));
                default -> throw new IllegalArgumentException(USAGE);
            };
            options.write(Path.of(args[2]), result);
            return "written=" + args[2];
        }
    }

    private static String calc(String[] args) throws IOException {
        require(args.length >= 4);
        var inputs = new TreeMap<String, RasterSource>();
        try (java.io.Closeable readers = () -> {
            IOException failure = null;
            for (var reader : inputs.values()) {
                try {
                    reader.close();
                } catch (IOException e) {
                    if (failure == null) failure = e;
                    else failure.addSuppressed(e);
                }
            }
            if (failure != null) throw failure;
        }) {
            int i = 3;
            for (; i < args.length && !args[i].startsWith("--"); i++) {
                int split = args[i].indexOf('=');
                require(split > 0 && split < args[i].length() - 1);
                String name = args[i].substring(0, split);
                require(!inputs.containsKey(name));
                inputs.put(name, open(args[i].substring(split + 1)));
            }
            var kernels = new TreeMap<String, double[][]>();
            while (i < args.length && args[i].equals("--kernel")) {
                require(++i < args.length);
                String[] pair = args[i++].split("=", 2);
                require(pair.length == 2 && !kernels.containsKey(pair[0]));
                String[] rows = pair[1].split("/", -1);
                double[][] kernel = new double[rows.length][];
                for (int row = 0; row < rows.length; row++) {
                    kernel[row] = Arrays.stream(rows[row].split(",", -1)).mapToDouble(Double::parseDouble).toArray();
                }
                kernels.put(pair[0], kernel);
            }
            writeOptions(args, i).write(Path.of(args[1]), RasterOperations.calc(args[2], inputs, kernels));
        }
        return "written=" + args[1];
    }

    private static String mosaic(String[] args) throws IOException {
        int end = 2;
        while (end < args.length && !args[end].startsWith("--")) end++;
        require(end > 2);
        var inputs = Arrays.stream(args, 2, end).map(Path::of).toList();
        var options = writeOptions(args, end);
        if (options.mask == null && options.profile == null) {
            RasterOperations.mosaic(inputs, Path.of(args[1]), options.writer(), options.noData(), options.workers());
        } else {
            try (var mosaic = RasterMosaic.open(inputs, options.noData())) {
                options.write(Path.of(args[1]), mosaic);
            }
        }
        return "written=" + args[1];
    }

    private static OptionalDouble noData(String value) {
        return OptionalDouble.of(value.equalsIgnoreCase("nan") ? Double.NaN : Double.parseDouble(value));
    }

    private static String align(String[] args) throws IOException {
        require(args.length >= 5);
        var method = RasterOperations.Resampling.valueOf(args[4].toUpperCase(Locale.ROOT));
        OptionalDouble noData = OptionalDouble.empty();
        int options = 5;
        if (args.length > options && args[options].equals("--nodata")) {
            require(args.length > options + 1);
            noData = noData(args[options + 1]);
            options += 2;
        }
        var writer = writeOptions(args, options);
        var output = Path.of(args[3]);
        try (var reader = open(args[1]); var grid = open(args[2])) {
            for (var input : grid.inputs()) RasterWriter.checkAlias(output, input);
            writer.write(output, RasterOperations.align(reader, RasterGrid.from(grid.metadata()), method, CrsCatalog.load(), noData));
            return "written=" + args[3];
        }
    }

    private static String[] parts(String values, int count) {
        String[] parts = values.split(",", -1);
        require(parts.length == count);
        return parts;
    }

    private record WriteOptions(RasterWriter.Options writer, int workers, OptionalDouble noData, String mask,
            Profile profile) {
        void write(Path target, RasterSource source) throws IOException {
            try (var validity = mask == null ? null : open(mask)) {
                var data = validity == null ? source : RasterOperations.withMask(source, validity);
                var settings = profile == null ? writer
                        : RasterCompression.compare(data, writer, profile).getFirst().options();
                RasterWriter.write(target, data, settings, workers);
            }
        }
    }

    private static WriteOptions writeOptions(String[] args, int start) {
        boolean report = args[0].equals("compression");
        Profile profile = report ? Profile.BALANCED : null;
        boolean mosaic = args[0].equals("mosaic");
        int workers = mosaic ? RasterOperations.DEFAULT_WORKERS : 1;
        OptionalDouble noData = OptionalDouble.empty();
        var options = RasterWriter.Options.DEFAULT;
        var container = options.container();
        var compression = options.compression();
        var overview = options.overview();
        int predictor = options.predictor();
        int zstdLevel = 3, jpegQuality = 85;
        int width = options.tileWidth(), height = options.tileHeight();
        boolean cog = false, replace = false, sparse = false, automatic = false;
        String mask = null;
        var seen = new HashSet<String>();
        for (int i = start; i < args.length; i++) {
            String flag = args[i];
            require(seen.add(flag));
            if (report) require(flag.equals("--sparse") || flag.equals("--cog") || flag.equals("--profile"));
            if (flag.equals("--sparse")) {
                sparse = true;
                continue;
            }
            if (flag.equals("--cog")) {
                cog = true;
                continue;
            }
            if (flag.equals("--replace")) {
                replace = true;
                continue;
            }
            require(++i < args.length);
            String value = args[i];
            switch (flag) {
                case "--mask" -> mask = value;
                case "--profile" -> profile = Profile.valueOf(value.toUpperCase(Locale.ROOT));
                case "--threads" -> {
                    require(mosaic || args[0].equals("translate") || args[0].equals("calc"));
                    workers = Integer.parseInt(value);
                }
                case "--nodata" -> {
                    require(mosaic);
                    noData = noData(value);
                }
                case "--format" -> container = RasterWriter.Container.valueOf(value.toUpperCase(Locale.ROOT));
                case "--compression" -> {
                    automatic = value.equalsIgnoreCase("auto");
                    if (!automatic) compression = TiffCompression.valueOf(value.toUpperCase(Locale.ROOT));
                }
                case "--jpeg-quality" -> jpegQuality = Integer.parseInt(value);
                case "--zstd-level" -> zstdLevel = Integer.parseInt(value);
                case "--overview" -> overview = RasterWriter.Overview.valueOf(value.toUpperCase(Locale.ROOT));
                case "--predictor" -> predictor = Integer.parseInt(value);
                case "--tile" -> {
                    String[] size = value.split(",", -1);
                    require(size.length == 2);
                    width = Integer.parseInt(size[0]);
                    height = Integer.parseInt(size[1]);
                }
                default -> require(false);
            }
        }
        require(cog || !seen.contains("--overview"));
        if (profile != null && seen.contains("--compression") && !automatic) {
            throw new IllegalArgumentException("--profile requires automatic compression");
        }
        if (automatic && profile == null) profile = Profile.BALANCED;
        if (profile != null && (seen.contains("--predictor") || seen.contains("--tile"))) {
            throw new IllegalArgumentException("--compression auto selects predictor and tile dimensions");
        }
        if (compression != TiffCompression.ZSTD && seen.contains("--zstd-level")) {
            throw new IllegalArgumentException("--zstd-level requires --compression zstd");
        }
        if (compression != TiffCompression.JPEG && seen.contains("--jpeg-quality")) {
            throw new IllegalArgumentException("--jpeg-quality requires --compression jpeg");
        }
        var writer = new RasterWriter.Options(container, cog, compression, predictor, width, height, overview, replace,
                compression == TiffCompression.ZSTD ? zstdLevel : 0,
                compression == TiffCompression.JPEG ? jpegQuality : 0);
        return new WriteOptions(sparse ? writer.withSparse() : writer, workers, noData, mask, profile);
    }

    private static CrsCatalog catalogue(String[] args, int start) throws IOException {
        if (args.length == start) return CrsCatalog.load();
        require(args.length == start + 2 && args[start].equals("--catalog"));
        return CrsCatalog.load(Path.of(args[start + 1]));
    }

    private static void require(boolean valid) {
        if (!valid) {
            throw new IllegalArgumentException(USAGE);
        }
    }

    private record Selection(int overview, int band) {
        RasterSamples read(RasterSource source, int col, int row, int width, int height) throws IOException {
            if (overview < 0) return source.readBand(band, col, row, width, height);
            if (source instanceof RasterReader reader) {
                return reader.readOverviewBand(overview, band, col, row, width, height);
            }
            throw new IllegalArgumentException("Virtual mosaic has no overviews");
        }
    }

    private static Selection selection(String[] args, int start, boolean allowBand) {
        require(args.length >= start && (args.length - start) % 2 == 0);
        int overview = -1;
        int band = -1;
        for (int i = start; i < args.length; i += 2) {
            int index = Integer.parseInt(args[i + 1]);
            require(index >= 0);
            if (args[i].equals("--overview") && overview < 0) {
                overview = index;
            } else {
                require(allowBand && args[i].equals("--band") && band < 0);
                band = index;
            }
        }
        return new Selection(overview, Math.max(0, band));
    }

    private static String info(RasterMetadata metadata, RasterReader.Storage storage) {
        var info = new StringBuilder();
        info.append("size=").append(metadata.width()).append(',').append(metadata.height()).append('\n');
        info.append("bands=").append(metadata.bandCount()).append('\n');
        info.append("sampleType=").append(metadata.sampleType()).append('\n');
        if (storage == null) {
            info.append("container=Virtual mosaic\n");
        } else {
            info.append("byteOrder=").append(storage.byteOrder()).append('\n');
            info.append("container=").append(storage.bigTiff() ? "BigTIFF" : "Classic TIFF").append('\n');
            info.append("compression=").append(storage.compression()).append('\n');
            info.append("predictor=").append(storage.predictor()).append('\n');
            info.append("planarConfiguration=").append(storage.planarConfiguration()).append('\n');
            info.append("layout=").append(storage.tiled() ? "tiles" : "strips").append('\n');
            info.append("block=").append(storage.blockWidth()).append(',').append(storage.blockHeight()).append('\n');
        }
        info.append("photometricInterpretation=").append(metadata.photometricInterpretation()).append('\n');
        info.append("alpha=").append(metadata.alpha()).append('\n');
        info.append("epsg=").append(code(metadata.horizontalEpsg())).append('\n');
        info.append("baseEpsg=").append(code(metadata.geoKeys().baseEpsg())).append('\n');
        info.append("verticalEpsg=").append(code(metadata.geoKeys().verticalEpsg())).append('\n');
        info.append("noData=").append(metadata.noData().isPresent()
                ? Double.toString(metadata.noData().getAsDouble()) : "absent").append('\n');
        info.append("georeferenced=").append(metadata.geoReference().isPresent());
        metadata.geoReference().ifPresent(geo -> {
            info.append("\nrasterType=").append(metadata.rasterType());
            info.append("\norigin=").append(geo.west()).append(',').append(geo.north());
            info.append("\nstep=").append(geo.stepX()).append(',').append(geo.stepY());
            info.append("\nextent=").append(geo.west()).append(',').append(geo.south())
                    .append(',').append(geo.east()).append(',').append(geo.north());
            info.append("\nfirstCenter=").append(geo.centerX(0)).append(',').append(geo.centerY(0));
            info.append("\nlastCenter=").append(geo.centerX(metadata.width() - 1)).append(',')
                    .append(geo.centerY(metadata.height() - 1));
        });
        GeoKeys keys = metadata.geoKeys();
        new TreeMap<>(keys.entries()).forEach((key, entry) -> {
            info.append("\ngeoKey.").append(key).append('=');
            info.append(switch (entry.type()) {
                case SHORT -> Arrays.toString(keys.shorts(key));
                case DOUBLE -> Arrays.toString(keys.doubles(key));
                case ASCII -> line(keys.text(key).orElseThrow());
            });
        });
        for (int band = 0; band < metadata.bandCount(); band++) {
            var values = metadata.bands().get(band);
            String prefix = "\nband." + band;
            values.description().ifPresent(value -> info.append(prefix).append(".description=").append(line(value)));
            values.unit().ifPresent(value -> info.append(prefix).append(".unit=").append(line(value)));
            values.colorInterpretation().ifPresent(value -> info.append(prefix).append(".colorInterpretation=").append(line(value)));
            values.scale().ifPresent(value -> info.append(prefix).append(".scale=").append(value));
            values.offset().ifPresent(value -> info.append(prefix).append(".offset=").append(value));
        }
        return info.toString();
    }

    private static String code(OptionalInt code) {
        return code.isPresent() ? Integer.toString(code.getAsInt()) : "absent";
    }

    private static String line(String value) {
        return value.replace("\\", "\\\\").replace("\r", "\\r").replace("\n", "\\n");
    }

    private static String formatSample(SampleType type, double value) {
        if (type == SampleType.Float32) return Float.toString((float) value);
        if (type == SampleType.Float64 || Double.isNaN(value)) return Double.toString(value);
        return Long.toString((long) value);
    }

    private static String stats(RasterSource source, Selection selection, RasterGrid.Window window,
            boolean valid, boolean exactSum) throws IOException {
        var data = source.metadata();
        if (selection.overview >= 0 && source instanceof RasterReader reader) {
            data = reader.overviewMetadata(selection.overview);
        }
        window.checkInside(data.width(), data.height());
        long count = 0, nan = 0;
        double sum = 0, correction = 0;
        double min = Double.POSITIVE_INFINITY, max = Double.NEGATIVE_INFINITY;
        BigDecimal exact = exactSum ? BigDecimal.ZERO : null;
        for (int row = window.row(); row < window.bottom();) {
            int h = Math.min(256, window.bottom() - row);
            for (int col = window.column(); col < window.right();) {
                int w = Math.min(256, window.right() - col);
                var values = selection.read(source, col, row, w, h);
                for (int i = 0; i < values.size(); i++) {
                    double value = values.value(i);
                    if (valid && (!values.validPixel(i) || !data.isValidSample(value))) continue;
                    if (Double.isNaN(value)) {
                        nan++;
                        continue;
                    }
                    count++;
                    min = Math.min(min, value);
                    max = Math.max(max, value);
                    if (!Double.isFinite(value)) continue;
                    if (exact != null) {
                        exact = exact.add(new BigDecimal(value));
                        continue;
                    }
                    double next = sum + value;
                    double adjusted = correction + (Math.abs(sum) >= Math.abs(value)
                            ? (sum - next) + value : (value - next) + sum);
                    if (!Double.isFinite(next + adjusted)) {
                        return stats(source, selection, window, valid, true);
                    }
                    sum = next;
                    correction = adjusted;
                }
                col += w;
            }
            row += h;
        }
        double mean = (sum + correction) / count;
        if (count == 0) mean = Double.NaN;
        else if (min == Double.NEGATIVE_INFINITY || max == Double.POSITIVE_INFINITY) mean = min + max;
        else if (exact != null) mean = exact.divide(BigDecimal.valueOf(count), MathContext.DECIMAL128).doubleValue();
        return "samples=" + (count + nan) + "\nnan=" + nan
                + "\nmin=" + formatSample(data.sampleType(), count == 0 ? Double.NaN : min)
                + "\nmax=" + formatSample(data.sampleType(), count == 0 ? Double.NaN : max)
                + "\nmean=" + mean;
    }
}
