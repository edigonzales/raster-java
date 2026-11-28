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
    private static final int LONG8 = 16;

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
            int bytes = type == SHORT ? 2 : type == LONG ? 4 : 8;
            scratch.clear().limit(bytes);
            readFully(file, position + index * bytes, scratch);
            return switch (type) {
                case SHORT -> Short.toUnsignedInt(scratch.getShort());
                case LONG -> Integer.toUnsignedLong(scratch.getInt());
                case LONG8 -> unsignedLong(scratch.getLong());
                default -> throw new AssertionError(type);
            };
        }
    }

    private final FileChannel file;
    private final long fileSize;
    private final ByteOrder order;
    private final boolean bigTiff;
    private final Map<Integer, Field> fields = new HashMap<>();

    private TiffDirectory(FileChannel file, long fileSize, ByteOrder order, boolean bigTiff) {
        this.file = file;
        this.fileSize = fileSize;
        this.order = order;
        this.bigTiff = bigTiff;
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
        boolean bigTiff = magic == 43;
        if (!bigTiff && magic != 42) {
            throw new IOException("Invalid TIFF magic: " + magic);
        }

        long offset;
        if (bigTiff) {
            if (header.getShort() != 8 || header.getShort() != 0) {
                throw new IOException("Invalid BigTIFF offset size or reserved word");
            }
            header.clear();
            readFully(file, 8, header);
            offset = unsignedLong(header.getLong());
        } else {
            offset = Integer.toUnsignedLong(header.getInt());
        }
        var directory = new TiffDirectory(file, file.size(), order, bigTiff);
        directory.readEntries(offset);
        return directory.image();
    }

    private void readEntries(long offset) throws IOException {
        int countBytes = bigTiff ? 8 : 2;
        int slotBytes = bigTiff ? 8 : 4;
        checkRange(fileSize, bigTiff, offset, countBytes, "first IFD");
        ByteBuffer countBuffer = readAt(offset, countBytes);
        long entries = bigTiff ? unsignedLong(countBuffer.getLong()) : Short.toUnsignedInt(countBuffer.getShort());
        if (entries > 65536) {
            throw new IOException("Too many TIFF IFD entries for 16-bit tag IDs");
        }
        int size = (int) entries * (4 + 2 * slotBytes) + slotBytes;
        long entriesStart = offset + countBytes;
        checkRange(fileSize, bigTiff, entriesStart, size, "first IFD entries");
        ByteBuffer data = readAt(entriesStart, size);
        for (int i = 0; i < entries; i++) {
            int tag = Short.toUnsignedInt(data.getShort());
            int type = Short.toUnsignedInt(data.getShort());
            long count = bigTiff ? unsignedLong(data.getLong()) : Integer.toUnsignedLong(data.getInt());
            long slot = entriesStart + data.position();
            long external = bigTiff ? data.getLong() : Integer.toUnsignedLong(data.getInt());
            switch (tag) {
                case 254, 255, 256, 257, 258, 259, 262, 266, 273, 274, 277, 278, 279,
                        284, 317, 322, 323, 324, 325, 338, 339,
                        PIXEL_SCALE, TIEPOINT, GEO_KEYS, GEO_DOUBLES, GEO_ASCII, NODATA -> {
                    int elementBytes = switch (type) {
                        case ASCII -> 1;
                        case SHORT -> 2;
                        case LONG -> 4;
                        case DOUBLE, LONG8 -> 8;
                        default -> throw new IOException("Invalid TIFF field type for tag " + tag);
                    };
                    if (count > Long.MAX_VALUE / elementBytes || (type == LONG8 && !bigTiff)) {
                        throw new IOException("Invalid TIFF field size or type for tag " + tag);
                    }
                    long bytes = count * elementBytes;
                    long position = bytes <= slotBytes ? slot : unsignedLong(external);
                    checkRange(fileSize, bigTiff, position, bytes, "tag " + tag);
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
        int bands = dimension(scalar(277, 1, false), "band count");
        SampleType sampleType = SampleType.fromTiff(uniformSampleTag(258, bands), uniformSampleTag(339, bands));
        int photo = (int) scalar(262, -1, false);
        RasterMetadata.Alpha alpha = alpha(photo, bands, sampleType);
        if (scalar(274, 1, false) != 1 || scalar(266, 1, false) != 1) {
            throw new IOException("Unsupported TIFF orientation or fill order");
        }
        int planar = (int) scalar(284, 1, false);
        if (planar != 1 && planar != 2) {
            throw new IOException("Invalid TIFF planar configuration");
        }
        int compression = (int) scalar(259, 1, false);
        if (compression != 1 && compression != 5 && compression != 8 && compression != 32946 && compression != 50000) {
            throw new IOException("Unsupported TIFF compression: " + compression);
        }
        int predictor = (int) scalar(317, 1, false);
        if (predictor != 1 && (compression == 1 || (predictor != (sampleType.floatingPoint() ? 3 : 2)))) {
            throw new IOException("Unsupported TIFF predictor for sample type or compression: " + predictor);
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

        long rowBytes = (long) blockWidth * (planar == 1 ? bands : 1) * sampleType.bytes();
        if (rowBytes > Long.MAX_VALUE / blockHeight) {
            throw new IOException("TIFF block size overflows");
        }
        long blockCount = (1L + (width - 1) / blockWidth) * (1L + (height - 1) / blockHeight);
        if (planar == 2) {
            if (blockCount > Long.MAX_VALUE / bands) {
                throw new IOException("TIFF block table entry count overflows");
            }
            blockCount *= bands;
        }
        Field offsets = blockTable(tiled ? 324 : 273, blockCount);
        Field counts = blockTable(tiled ? 325 : 279, blockCount);

        Map<Integer, Integer> keys = geoKeys();
        int rasterType = keys.getOrDefault(RASTER_TYPE, 1);
        if (rasterType != 1) {
            throw new IOException(rasterType == 2 ? "Unsupported GeoTIFF PixelIsPoint"
                    : "Unsupported GeoTIFF raster type: " + rasterType);
        }
        var metadata = new RasterMetadata(width, height, order, bigTiff, bands, sampleType, compression, predictor,
                planar, photo, alpha, tiled, blockWidth, blockHeight,
                keys, horizontalEpsg(keys), geoReference(width, height), noData());
        return new Image(metadata, offsets, counts);
    }

    private int uniformSampleTag(int tag, int bands) throws IOException {
        Field field = fields.get(tag);
        if (field == null) {
            return 1;
        }
        ByteBuffer values = shortValues(field, bands, tag);
        int first = Short.toUnsignedInt(values.getShort());
        while (values.hasRemaining()) {
            if (Short.toUnsignedInt(values.getShort()) != first) {
                throw new IOException("Mixed TIFF sample types in tag " + tag);
            }
        }
        return first;
    }

    private RasterMetadata.Alpha alpha(int photo, int bands, SampleType type) throws IOException {
        if ((photo != 0 && photo != 1 && photo != 2)
                || (photo == 2 && (type != SampleType.UInt8 || bands < 3 || bands > 4))) {
            throw new IOException("Unsupported TIFF photometric interpretation or RGB layout: " + photo);
        }
        Field field = fields.get(338);
        if (field != null) {
            ByteBuffer values = shortValues(field, bands - (photo == 2 ? 3 : 1), 338);
            while (values.hasRemaining()) {
                int value = Short.toUnsignedInt(values.getShort());
                if (value == 0) continue;
                if (photo == 2 && (value == 1 || value == 2)) {
                    return value == 1 ? RasterMetadata.Alpha.ASSOCIATED : RasterMetadata.Alpha.UNASSOCIATED;
                }
                throw new IOException("Unsupported TIFF extra sample interpretation: " + value);
            }
        }
        return RasterMetadata.Alpha.NONE;
    }

    private ByteBuffer shortValues(Field field, int count, int tag) throws IOException {
        if (field.type != SHORT || field.count != count || count <= 0) {
            throw new IOException("Invalid TIFF sample tag " + tag);
        }
        return readAt(field.position, count * Short.BYTES);
    }

    private long scalar(int tag, long fallback, boolean allowLong) throws IOException {
        Field field = fields.get(tag);
        if (field == null) {
            return fallback;
        }
        if (field.count != 1 || (field.type != SHORT && !(allowLong && longType(field.type)))) {
            throw new IOException("Invalid scalar TIFF tag " + tag);
        }
        return field.unsigned(file, ByteBuffer.allocate(8).order(order), 0);
    }

    private Field blockTable(int tag, long count) throws IOException {
        Field field = fields.get(tag);
        if (field == null || field.count != count || (!longType(field.type) && field.type != SHORT)) {
            throw new IOException("Invalid TIFF block table tag " + tag + ", expected " + count + " entries");
        }
        return field;
    }

    private static boolean longType(int type) {
        return type == LONG || type == LONG8;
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

    static void checkRange(long fileSize, boolean bigTiff, long position, long length, String description)
            throws IOException {
        if (position < (bigTiff ? 16 : 8) || length <= 0 || position > fileSize || length > fileSize - position) {
            throw new IOException("Invalid TIFF range for " + description + " (offset " + position
                    + ", bytes " + length + ", file bytes " + fileSize + ")");
        }
    }

    private static long unsignedLong(long value) throws IOException {
        if (value < 0) {
            throw new IOException("Unsigned BigTIFF value exceeds the Java file position range");
        }
        return value;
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
