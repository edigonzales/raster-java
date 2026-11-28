package ch.so.agi.raster;

import java.io.EOFException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;

final class TiffDirectory {
    private static final int ASCII = 2;
    private static final int SHORT = 3;
    private static final int LONG = 4;
    private static final int DOUBLE = 12;

    private static final int PIXEL_SCALE = 33550;
    private static final int TIEPOINT = 33922;
    private static final int GEO_KEYS = 34735;
    private static final int GEO_DOUBLES = 34736;
    private static final int GEO_ASCII = 34737;
    private static final int NODATA = 42113;
    private static final int MODEL_TYPE = 1024;
    private static final int RASTER_TYPE = 1025;
    private static final int GEODETIC_CRS = 2048;
    private static final int PROJECTED_CRS = 3072;

    record Image(RasterMetadata metadata, Field offsets, Field byteCounts) {}

    record Field(int type, long count, long position) {
        long unsigned(FileChannel file, ByteBuffer scratch, long index) throws IOException {
            int bytes = type == SHORT ? 2 : 4;
            scratch.clear().limit(bytes);
            readFully(file, position + index * bytes, scratch);
            return type == SHORT ? Short.toUnsignedInt(scratch.getShort()) : Integer.toUnsignedLong(scratch.getInt());
        }
    }

    private final FileChannel file;
    private final long fileSize;
    private final ByteOrder order;
    private final Map<Integer, Field> fields = new HashMap<>();

    private TiffDirectory(FileChannel file, long fileSize, ByteOrder order) {
        this.file = file;
        this.fileSize = fileSize;
        this.order = order;
    }

    static Image read(FileChannel file) throws IOException {
        var header = ByteBuffer.allocate(8);
        readFully(file, 0, header);
        int marker = Short.toUnsignedInt(header.getShort());
        ByteOrder order = switch (marker) {
            case 0x4949 -> ByteOrder.LITTLE_ENDIAN;
            case 0x4d4d -> ByteOrder.BIG_ENDIAN;
            default -> throw new IOException("Invalid TIFF byte order");
        };
        header.order(order);
        int magic = Short.toUnsignedInt(header.getShort());
        if (magic == 43) {
            throw new IOException("Unsupported BigTIFF");
        }
        if (magic != 42) {
            throw new IOException("Invalid TIFF magic: " + magic);
        }

        long offset = Integer.toUnsignedLong(header.getInt());
        var directory = new TiffDirectory(file, file.size(), order);
        directory.readEntries(offset);
        return directory.image();
    }

    private void readEntries(long offset) throws IOException {
        checkRange(fileSize, offset, 2, "first IFD");
        int entries = Short.toUnsignedInt(readAt(offset, 2).getShort());
        int size = entries * 12 + 4;
        checkRange(fileSize, offset + 2, size, "first IFD entries");
        ByteBuffer data = readAt(offset + 2, size);
        for (int i = 0; i < entries; i++) {
            int tag = Short.toUnsignedInt(data.getShort());
            int type = Short.toUnsignedInt(data.getShort());
            long count = Integer.toUnsignedLong(data.getInt());
            long slot = offset + 2 + data.position();
            long external = Integer.toUnsignedLong(data.getInt());
            switch (tag) {
                case 254, 255, 256, 257, 258, 259, 262, 266, 273, 274, 277, 278, 279,
                        284, 317, 322, 323, 324, 325, 338, 339,
                        PIXEL_SCALE, TIEPOINT, GEO_KEYS, GEO_DOUBLES, GEO_ASCII, NODATA -> {
                    int elementBytes = switch (type) {
                        case ASCII -> 1;
                        case SHORT -> 2;
                        case LONG -> 4;
                        case DOUBLE -> 8;
                        default -> throw new IOException("Invalid TIFF field type for tag " + tag);
                    };
                    long bytes = count * elementBytes;
                    long position = bytes <= 4 ? slot : external;
                    checkRange(fileSize, position, bytes, "tag " + tag);
                    if (fields.putIfAbsent(tag, new Field(type, count, position)) != null) {
                        throw new IOException("Duplicate TIFF tag " + tag);
                    }
                }
                case 33920, 34264, 50844 ->
                        throw new IOException("Unsupported TIFF georeferencing tag " + tag);
                default -> {
                    // Tags unrelated to the first image's supported pixel and geospatial data.
                }
            }
        }
    }

    private Image image() throws IOException {
        int width = dimension(scalar(256, -1, true), "width");
        int height = dimension(scalar(257, -1, true), "height");
        if ((scalar(254, 0, true) & 5) != 0 || scalar(255, 1, false) == 2) {
            throw new IOException("First TIFF IFD is a reduced image or mask");
        }
        if (scalar(277, 1, false) != 1 || fields.containsKey(338)) {
            throw new IOException("Only one TIFF band without extra samples is supported");
        }
        if (scalar(258, 1, false) != 32 || scalar(339, 1, false) != 3) {
            throw new IOException("Only IEEE Float32 TIFF samples are supported");
        }
        long photo = scalar(262, -1, false);
        if (photo != 0 && photo != 1) {
            throw new IOException("Only grayscale TIFF photometric interpretation is supported");
        }
        if (scalar(274, 1, false) != 1 || scalar(266, 1, false) != 1) {
            throw new IOException("Unsupported TIFF orientation or fill order");
        }
        long planar = scalar(284, 1, false);
        if (planar != 1 && planar != 2) {
            throw new IOException("Invalid TIFF planar configuration");
        }
        int compression = (int) scalar(259, 1, false);
        if (compression != 1 && compression != 8 && compression != 32946) {
            throw new IOException("Unsupported TIFF compression: " + compression);
        }
        if (scalar(317, 1, false) != 1) {
            throw new IOException("Unsupported TIFF predictor");
        }

        boolean tiled = fields.containsKey(322) || fields.containsKey(323)
                || fields.containsKey(324) || fields.containsKey(325);
        int blockWidth = width;
        int blockHeight;
        if (tiled) {
            if (fields.containsKey(273) || fields.containsKey(278) || fields.containsKey(279)) {
                throw new IOException("Conflicting TIFF strip and tile tags");
            }
            blockWidth = dimension(scalar(322, -1, true), "tile width");
            blockHeight = dimension(scalar(323, -1, true), "tile height");
            if (blockWidth % 16 != 0 || blockHeight % 16 != 0) {
                throw new IOException("TIFF tile dimensions must be multiples of 16");
            }
        } else {
            long rows = scalar(278, 0xffff_ffffL, true);
            blockHeight = dimension(Math.min(rows, height), "rows per strip");
        }

        if ((long) blockWidth * blockHeight > Long.MAX_VALUE / Float.BYTES) {
            throw new IOException("TIFF block size overflows");
        }
        long blockCount = (1L + (width - 1) / blockWidth) * (1L + (height - 1) / blockHeight);
        Field offsets = blockTable(tiled ? 324 : 273, blockCount, !tiled);
        Field counts = blockTable(tiled ? 325 : 279, blockCount, true);

        Map<Integer, Integer> keys = geoKeys();
        int rasterType = keys.getOrDefault(RASTER_TYPE, 1);
        if (rasterType != 1) {
            throw new IOException(rasterType == 2 ? "Unsupported GeoTIFF PixelIsPoint"
                    : "Unsupported GeoTIFF raster type: " + rasterType);
        }
        var metadata = new RasterMetadata(width, height, order, compression, tiled, blockWidth, blockHeight,
                keys, horizontalEpsg(keys), geoReference(width, height), noData());
        return new Image(metadata, offsets, counts);
    }

    private long scalar(int tag, long fallback, boolean allowLong) throws IOException {
        Field field = fields.get(tag);
        if (field == null) {
            return fallback;
        }
        if (field.count != 1 || (field.type != SHORT && !(allowLong && field.type == LONG))) {
            throw new IOException("Invalid scalar TIFF tag " + tag);
        }
        return field.unsigned(file, ByteBuffer.allocate(4).order(order), 0);
    }

    private Field blockTable(int tag, long count, boolean allowShort) throws IOException {
        Field field = fields.get(tag);
        if (field == null || field.count != count || (field.type != LONG && !(allowShort && field.type == SHORT))) {
            throw new IOException("Invalid TIFF block table tag " + tag + ", expected " + count + " entries");
        }
        return field;
    }

    private static int dimension(long value, String name) throws IOException {
        if (value <= 0 || value > Integer.MAX_VALUE) {
            throw new IOException("Invalid TIFF " + name + ": " + value);
        }
        return (int) value;
    }

    private Map<Integer, Integer> geoKeys() throws IOException {
        Field directory = geoField(GEO_KEYS, SHORT);
        Field doubles = geoField(GEO_DOUBLES, DOUBLE);
        Field ascii = geoField(GEO_ASCII, ASCII);
        if (directory == null) {
            if (doubles != null || ascii != null) {
                throw new IOException("GeoTIFF parameters without a GeoKey directory");
            }
            return Map.of();
        }
        if (directory.count < 4) {
            throw new IOException("Truncated GeoTIFF GeoKey directory");
        }
        ByteBuffer header = readAt(directory.position, 8);
        if (header.getShort() != 1 || header.getShort() != 1 || Short.toUnsignedInt(header.getShort()) > 1) {
            throw new IOException("Unsupported GeoTIFF GeoKey directory version");
        }
        int keyCount = Short.toUnsignedInt(header.getShort());
        int entriesEnd = 4 + keyCount * 4;
        if (entriesEnd > directory.count) {
            throw new IOException("Truncated GeoTIFF GeoKey entries");
        }
        ByteBuffer entries = readAt(directory.position + 8, keyCount * 8);
        var keys = new HashMap<Integer, Integer>();
        var seen = new HashSet<Integer>();
        for (int i = 0; i < keyCount; i++) {
            int key = Short.toUnsignedInt(entries.getShort());
            int location = Short.toUnsignedInt(entries.getShort());
            int count = Short.toUnsignedInt(entries.getShort());
            int value = Short.toUnsignedInt(entries.getShort());
            if (!seen.add(key) || count == 0) {
                throw new IOException("Invalid or duplicate GeoTIFF key " + key);
            }
            if (location == 0) {
                if (count != 1) {
                    throw new IOException("Invalid inline GeoTIFF key " + key);
                }
                keys.put(key, value);
                continue;
            }
            Field parameters = switch (location) {
                case GEO_KEYS -> directory;
                case GEO_DOUBLES -> doubles;
                case GEO_ASCII -> ascii;
                default -> null;
            };
            if (parameters == null || (long) value + count > parameters.count
                    || (location == GEO_KEYS && value < entriesEnd)) {
                throw new IOException("Invalid GeoTIFF parameter reference for key " + key);
            }
            if (location == GEO_KEYS && count == 1) {
                keys.put(key, Short.toUnsignedInt(readAt(directory.position + value * 2L, 2).getShort()));
            } else if (key == MODEL_TYPE || key == RASTER_TYPE || key == GEODETIC_CRS || key == PROJECTED_CRS) {
                throw new IOException("Expected a scalar SHORT for GeoTIFF key " + key);
            }
        }
        return keys;
    }

    private static OptionalInt horizontalEpsg(Map<Integer, Integer> keys) throws IOException {
        int model = keys.getOrDefault(MODEL_TYPE, 0);
        int projected = keys.getOrDefault(PROJECTED_CRS, 0);
        int geodetic = keys.getOrDefault(GEODETIC_CRS, 0);
        if (model == 3) {
            throw new IOException("Unsupported geocentric GeoTIFF model");
        }
        if (model == 2 && projected != 0) {
            throw new IOException("Conflicting geographic model and projected GeoTIFF CRS");
        }
        int code = model == 2 ? geodetic : projected;
        return code >= 1024 && code <= 32766 ? OptionalInt.of(code) : OptionalInt.empty();
    }

    private Optional<RasterMetadata.GeoReference> geoReference(int width, int height) throws IOException {
        Field scale = geoField(PIXEL_SCALE, DOUBLE);
        Field tie = geoField(TIEPOINT, DOUBLE);
        if (scale == null && tie == null) {
            return Optional.empty();
        }
        if (scale == null || scale.count != 3 || tie == null || tie.count % 6 != 0) {
            throw new IOException("GeoTIFF requires a pixel scale and complete tiepoints");
        }

        ByteBuffer scales = readAt(scale.position, 24);
        double dx = scales.getDouble();
        double dy = -scales.getDouble();
        if (!(dx > 0 && dy < 0 && Double.isFinite(dx) && Double.isFinite(dy)
                && Double.isFinite(scales.getDouble()))) {
            throw new IOException("Unsupported GeoTIFF pixel scale for a north-up raster");
        }

        var point = ByteBuffer.allocate(48).order(order);
        double west = 0;
        double north = 0;
        double anchorX = 0;
        double anchorY = 0;
        for (long i = 0; i < tie.count; i += 6) {
            point.clear();
            readFully(file, tie.position + i * 8, point);
            double col = point.getDouble();
            double row = point.getDouble();
            double rasterZ = point.getDouble();
            double x = point.getDouble();
            double y = point.getDouble();
            double modelZ = point.getDouble();
            double pointWest = Math.fma(-col, dx, x);
            double pointNorth = Math.fma(-row, dy, y);
            if (!(Double.isFinite(pointWest) && Double.isFinite(pointNorth)
                    && Double.isFinite(rasterZ) && Double.isFinite(modelZ))) {
                throw new IOException("Non-finite GeoTIFF tiepoint or origin");
            }
            if (i == 0) {
                west = pointWest;
                north = pointNorth;
                anchorX = x;
                anchorY = y;
            } else if (!sameOrigin(west, pointWest, anchorX, x) || !sameOrigin(north, pointNorth, anchorY, y)) {
                throw new IOException("Conflicting GeoTIFF tiepoints");
            }
        }
        double east = Math.fma(width, dx, west);
        double south = Math.fma(height, dy, north);
        if (!(Double.isFinite(east) && Double.isFinite(south) && east > west && north > south)) {
            throw new IOException("GeoTIFF raster extent is not representable");
        }
        return Optional.of(new RasterMetadata.GeoReference(west, north, east, south, dx, dy));
    }

    private static boolean sameOrigin(double first, double other, double firstModel, double otherModel) {
        // Rounded model coordinates can nearly cancel when translated to the grid origin.
        double tolerance = 0.5 * (Math.ulp(firstModel) + Math.ulp(otherModel) + Math.ulp(first) + Math.ulp(other));
        return Math.abs(first - other) <= tolerance;
    }

    private OptionalDouble noData() throws IOException {
        Field field = geoField(NODATA, ASCII);
        if (field == null) {
            return OptionalDouble.empty();
        }
        // GDAL writes a single floating-point number, with at most 18 significant digits.
        if (field.count < 2 || field.count > 128) {
            throw new IOException("Invalid GDAL_NODATA length");
        }
        byte[] bytes = readAt(field.position, (int) field.count).array();
        if (bytes[bytes.length - 1] != 0) {
            throw new IOException("Unterminated GDAL_NODATA");
        }
        String value = new String(bytes, 0, bytes.length - 1, StandardCharsets.US_ASCII)
                .strip().toLowerCase(Locale.ROOT);
        try {
            return OptionalDouble.of(switch (value) {
                case "nan", "+nan", "-nan" -> Double.NaN;
                case "inf", "+inf", "infinity", "+infinity" -> Double.POSITIVE_INFINITY;
                case "-inf", "-infinity" -> Double.NEGATIVE_INFINITY;
                default -> {
                    if (!value.matches("[+-]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:e[+-]?[0-9]+)?")) {
                        throw new NumberFormatException(value);
                    }
                    double number = Double.parseDouble(value);
                    if (!Double.isFinite(number)) {
                        throw new NumberFormatException(value);
                    }
                    yield number;
                }
            });
        } catch (NumberFormatException e) {
            throw new IOException("Invalid GDAL_NODATA number", e);
        }
    }

    private Field geoField(int tag, int type) throws IOException {
        Field field = fields.get(tag);
        if (field != null && (field.type != type || field.count == 0)) {
            throw new IOException("Invalid TIFF tag " + tag);
        }
        return field;
    }

    private ByteBuffer readAt(long position, int bytes) throws IOException {
        var buffer = ByteBuffer.allocate(bytes).order(order);
        readFully(file, position, buffer);
        return buffer;
    }

    static void checkRange(long fileSize, long position, long length, String description) throws IOException {
        if (position < 8 || length <= 0 || position > fileSize || length > fileSize - position) {
            throw new IOException("Invalid TIFF range for " + description + " (offset " + position
                    + ", bytes " + length + ", file bytes " + fileSize + ")");
        }
    }

    static void readFully(FileChannel file, long position, ByteBuffer target) throws IOException {
        while (target.hasRemaining()) {
            int read = file.read(target, position);
            if (read < 0) {
                throw new EOFException("Truncated TIFF at file offset " + position);
            }
            if (read == 0) {
                throw new IOException("TIFF read made no progress at file offset " + position);
            }
            position += read;
        }
        target.flip();
    }
}
