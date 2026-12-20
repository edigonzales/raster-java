package ch.so.agi.raster;

import static ch.so.agi.raster.TiffTags.*;

import ch.so.agi.crs.GeoKeys;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;

final class TiffDirectory {
    record Image(RasterMetadata metadata, RasterReader.Storage storage, Field offsets, Field byteCounts,
                 JpegDecoder.Settings jpeg) {}

    private record Size(int width, int height) {
        Size(Image image) { this(image.metadata.width(), image.metadata.height()); }
    }

    record Images(Image main, List<Image> overviews, Map<Image, Image> masks) {}

    private static final class UnsupportedImage extends IOException {
        UnsupportedImage(String message) {
            super(message);
        }
    }

    record Field(int type, long count, long position) {
        long unsigned(TiffSource file, ByteBuffer scratch, long index) throws IOException {
            int bytes = type == SHORT ? 2 : type == LONG || type == IFD ? 4 : 8;
            scratch.clear().limit(bytes);
            file.readFully(position + index * bytes, scratch);
            return switch (type) {
                case SHORT -> Short.toUnsignedInt(scratch.getShort());
                case LONG, IFD -> Integer.toUnsignedLong(scratch.getInt());
                case LONG8, IFD8 -> unsignedLong(scratch.getLong());
                default -> throw new AssertionError(type);
            };
        }
    }

    private final TiffSource file;
    private final long fileSize;
    private final ByteOrder order;
    private final boolean bigTiff;
    private final Map<Integer, Field> fields = new HashMap<>();

    private TiffDirectory(TiffSource file, long fileSize, ByteOrder order, boolean bigTiff) {
        this.file = file;
        this.fileSize = fileSize;
        this.order = order;
        this.bigTiff = bigTiff;
    }

    static Images read(TiffSource file) throws IOException {
        var header = ByteBuffer.allocate(8);
        file.readFully(0, header);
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
            file.readFully(8, header);
            offset = unsignedLong(header.getLong());
        } else {
            offset = Integer.toUnsignedLong(header.getInt());
        }
        var directory = new TiffDirectory(file, file.size(), order, bigTiff);
        long next = directory.parseEntries(offset, directory.readEntries(offset), false);
        Image main = directory.image(null, false);
        if (next == 0 && !directory.fields.containsKey(SUB_IFDS)) {
            return new Images(main, List.of(), Map.of());
        }
        var active = new HashSet<Long>();
        var finished = new HashMap<Long, Boolean>();
        var overviews = new ArrayList<Image>();
        var masks = new HashMap<Size, Image>();
        active.add(offset);
        directory.collectSubIfds(main.metadata, true, active, finished, 0, overviews, masks);
        directory.collect(next, main.metadata, true, active, finished, 0, overviews, masks);
        overviews.sort(Comparator.<Image>comparingLong(image ->
                (long) image.metadata.width() * image.metadata.height()).reversed());
        var paired = new java.util.IdentityHashMap<Image, Image>();
        if (!masks.isEmpty()) {
            var mask = masks.remove(new Size(main));
            if (mask == null) throw new IOException("Missing main TIFF mask");
            paired.put(main, mask);
            for (var image : overviews) {
                var level = masks.remove(new Size(image));
                if (level != null) paired.put(image, level);
            }
            if (!masks.isEmpty()) throw new IOException("Unmatched TIFF mask");
            overviews.removeIf(image -> !paired.containsKey(image));
        }
        return new Images(main, List.copyOf(overviews), paired);
    }

    private ByteBuffer readEntries(long offset) throws IOException {
        int countBytes = bigTiff ? 8 : 2;
        int slotBytes = bigTiff ? 8 : 4;
        checkRange(fileSize, bigTiff, offset, countBytes, "IFD");
        ByteBuffer countBuffer = readAt(offset, countBytes);
        long entries = bigTiff ? unsignedLong(countBuffer.getLong()) : Short.toUnsignedInt(countBuffer.getShort());
        if (entries > 65536) {
            throw new IOException("Too many TIFF IFD entries for 16-bit tag IDs");
        }
        int size = (int) entries * (4 + 2 * slotBytes) + slotBytes;
        long entriesStart = offset + countBytes;
        checkRange(fileSize, bigTiff, entriesStart, size, "IFD entries");
        return readAt(entriesStart, size);
    }

    private long parseEntries(long offset, ByteBuffer data, boolean classificationOnly) throws IOException {
        int slotBytes = bigTiff ? 8 : 4;
        long entriesStart = offset + (bigTiff ? 8 : 2);
        while (data.remaining() > slotBytes) {
            int tag = Short.toUnsignedInt(data.getShort());
            int type = Short.toUnsignedInt(data.getShort());
            long count = bigTiff ? unsignedLong(data.getLong()) : Integer.toUnsignedLong(data.getInt());
            long slot = entriesStart + data.position();
            long external = bigTiff ? data.getLong() : Integer.toUnsignedLong(data.getInt());
            if (classificationOnly && tag != NEW_SUBFILE_TYPE && tag != OLD_SUBFILE_TYPE
                    && tag != PHOTOMETRIC && tag != SUB_IFDS) continue;
            switch (tag) {
                case NEW_SUBFILE_TYPE, OLD_SUBFILE_TYPE, IMAGE_WIDTH, IMAGE_HEIGHT, BITS_PER_SAMPLE,
                        COMPRESSION, PHOTOMETRIC, FILL_ORDER, STRIP_OFFSETS, ORIENTATION, SAMPLES_PER_PIXEL,
                        ROWS_PER_STRIP, STRIP_BYTE_COUNTS, PLANAR_CONFIGURATION, PREDICTOR,
                        TILE_WIDTH, TILE_HEIGHT, TILE_OFFSETS, TILE_BYTE_COUNTS, SUB_IFDS, EXTRA_SAMPLES, SAMPLE_FORMAT,
                        PIXEL_SCALE, TIEPOINT, MODEL_TRANSFORMATION, GeoKeys.DIRECTORY, GeoKeys.DOUBLES,
                        JPEG_TABLES, YCBCR_COEFFICIENTS, YCBCR_SUBSAMPLING, YCBCR_POSITIONING, REFERENCE_BLACK_WHITE,
                        GeoKeys.ASCII, GDAL_METADATA, NODATA -> {
                    int elementBytes = switch (type) {
                        case ASCII, UNDEFINED -> 1;
                        case SHORT -> 2;
                        case LONG, IFD -> 4;
                        case RATIONAL, DOUBLE, LONG8, IFD8 -> 8;
                        default -> throw new IOException("Invalid TIFF field type for tag " + tag);
                    };
                    if (count > Long.MAX_VALUE / elementBytes || ((type == LONG8 || type == IFD8) && !bigTiff)) {
                        throw new IOException("Invalid TIFF field size or type for tag " + tag);
                    }
                    long bytes = count * elementBytes;
                    long position = bytes <= slotBytes ? slot : unsignedLong(external);
                    checkRange(fileSize, bigTiff, position, bytes, "tag " + tag);
                    if (fields.putIfAbsent(tag, new Field(type, count, position)) != null) {
                        throw new IOException("Duplicate TIFF tag " + tag);
                    }
                }
                case 33920, 50844 ->
                        throw new IOException("Unsupported TIFF georeferencing tag " + tag);
                default -> {
                    // Tags unrelated to the first image's supported pixel and geospatial data.
                }
            }
        }
        return bigTiff ? unsignedLong(data.getLong()) : Integer.toUnsignedLong(data.getInt());
    }

    private void collect(long offset, RasterMetadata main, boolean associated, Set<Long> active,
            Map<Long, Boolean> finished, int depth, List<Image> overviews, Map<Size, Image> masks) throws IOException {
        var chain = new ArrayList<Long>();
        while (offset != 0) {
            Boolean inspected = finished.get(offset);
            if (inspected != null && (inspected || !associated)) break;
            if (!active.add(offset)) throw new IOException("Cyclic TIFF IFD reference");
            chain.add(offset);
            var candidate = new TiffDirectory(file, fileSize, order, bigTiff);
            var entries = candidate.readEntries(offset);
            long next = candidate.parseEntries(offset, entries, true);
            long subfileType = candidate.scalar(NEW_SUBFILE_TYPE, 0, true);
            if (isMask(subfileType, candidate.scalar(PHOTOMETRIC, 0, false))) {
                candidate.fields.clear();
                candidate.parseEntries(offset, entries.rewind(), false);
                var size = new Size(dimension(candidate.scalar(IMAGE_WIDTH, -1, true), "mask width"),
                        dimension(candidate.scalar(IMAGE_HEIGHT, -1, true), "mask height"));
                if (!associated || (subfileType & 4) == 0 || candidate.fields.containsKey(SUB_IFDS)
                        || candidate.isReduced(subfileType) == (size.width == main.width() && size.height == main.height())
                        || masks.putIfAbsent(size, candidate.image(main.rasterType(), true)) != null) {
                    throw new IOException("Invalid or duplicate internal TIFF mask");
                }
                offset = next;
                continue;
            }
            if (!candidate.isReduced(subfileType)) break; // A different full-resolution page starts here.

            Image compatible = null;
            if (associated) {
                candidate.fields.clear();
                candidate.parseEntries(offset, entries.rewind(), false);
                try {
                    compatible = inherit(main, candidate.image(main.rasterType(), false));
                    if (compatible != null) overviews.add(compatible);
                } catch (UnsupportedImage unsupported) {
                    // A reduced image with a codec or sample layout outside the reader's supported set.
                }
            }
            candidate.collectSubIfds(main, compatible != null, active, finished, depth, overviews, masks);
            offset = next;
        }
        for (long entry : chain) {
            finished.put(entry, associated);
            active.remove(entry);
        }
    }

    private static boolean isMask(long subfileType, long photometric) {
        return (subfileType & 4) != 0 || photometric == 4;
    }

    private boolean isReduced(long subfileType) throws IOException {
        return (subfileType & 1) != 0 || scalar(OLD_SUBFILE_TYPE, 1, false) == 2;
    }

    private void collectSubIfds(RasterMetadata main, boolean associated, Set<Long> active,
            Map<Long, Boolean> finished, int depth, List<Image> overviews, Map<Size, Image> masks) throws IOException {
        Field field = fields.get(SUB_IFDS);
        if (field == null) return;
        if (depth == 32 || (field.type != LONG && field.type != LONG8 && field.type != IFD && field.type != IFD8)) {
            throw new IOException("Unsupported TIFF SubIFD reference");
        }
        var scratch = ByteBuffer.allocate(Long.BYTES).order(order);
        for (long i = 0; i < field.count; i++) {
            collect(field.unsigned(file, scratch, i), main, associated, active, finished, depth + 1, overviews, masks);
        }
    }

    private static Image inherit(RasterMetadata main, Image overview) {
        RasterMetadata own = overview.metadata;
        if (overview.jpeg != null && main.noData().isPresent()) return null;
        if (own.width() > main.width() || own.height() > main.height()
                || (own.width() == main.width() && own.height() == main.height())
                || own.sampleType() != main.sampleType() || own.bandCount() != main.bandCount()
                || own.photometricInterpretation() != main.photometricInterpretation() || own.alpha() != main.alpha()
                || own.rasterType() != main.rasterType()
                || (own.noData().isPresent() && !own.noData().equals(main.noData()))
                || !compatibleKeys(main.geoKeys(), own.geoKeys())) return null;
        for (int band = 0; band < own.bandCount(); band++) {
            var explicit = own.bands().get(band);
            if (!explicit.equals(RasterMetadata.BandMetadata.EMPTY)
                    && !explicit.equals(main.bands().get(band))) return null;
        }
        var grid = main.geoReference().map(geo -> new RasterMetadata.GeoReference(
                geo.west(), geo.north(), geo.east(), geo.south(),
                geo.stepX() * ((double) main.width() / own.width()),
                geo.stepY() * ((double) main.height() / own.height()), geo.scaleZ(), geo.offsetZ()));
        if (grid.isPresent() && (!Double.isFinite(grid.get().stepX()) || !Double.isFinite(grid.get().stepY()))) {
            return null;
        }
        if (own.geoReference().isPresent()
                && (grid.isEmpty() || !sameGrid(own.geoReference().get(), grid.get(), own.width(), own.height()))) return null;
        var metadata = main.withGrid(own.width(), own.height(), grid, main.sampleType(), main.noData());
        return new Image(metadata, overview.storage, overview.offsets, overview.byteCounts, overview.jpeg);
    }

    private static boolean compatibleKeys(GeoKeys main, GeoKeys own) {
        for (var entry : own.entries().entrySet()) {
            int code = entry.getKey();
            if (code == GeoKeys.RASTER) continue; // The resolved raster convention was compared separately.
            var expected = main.entries().get(code);
            if (expected == null || expected.type() != entry.getValue().type()) return false;
            boolean equal = switch (expected.type()) {
                case ASCII -> main.text(code).equals(own.text(code));
                case DOUBLE -> Arrays.equals(main.doubles(code), own.doubles(code));
                case SHORT -> Arrays.equals(main.shorts(code), own.shorts(code));
            };
            if (!equal) return false;
        }
        return true;
    }

    static boolean sameGrid(RasterMetadata.GeoReference first, RasterMetadata.GeoReference second,
            int width, int height) {
        return RasterMath.near(first.west(), second.west())
                && RasterMath.near(first.north(), second.north())
                && RasterMath.sameEdge(first.east(), second.east(), second.stepX(), width)
                && RasterMath.sameEdge(first.south(), second.south(), second.stepY(), height)
                && RasterMath.near(first.scaleZ(), second.scaleZ()) && RasterMath.near(first.offsetZ(), second.offsetZ());
    }

    private Image image(RasterMetadata.RasterType inheritedType, boolean mask) throws IOException {
        int width = dimension(scalar(IMAGE_WIDTH, -1, true), "width");
        int height = dimension(scalar(IMAGE_HEIGHT, -1, true), "height");
        long subfileType = scalar(NEW_SUBFILE_TYPE, 0, true);
        int photo = (int) scalar(PHOTOMETRIC, -1, false);
        if (!mask && isMask(subfileType, photo) || (inheritedType == null && isReduced(subfileType))) {
            throw new IOException("First TIFF IFD is a reduced image or mask");
        }
        int bands = dimension(scalar(SAMPLES_PER_PIXEL, 1, false), "band count");
        int bits = uniformSampleTag(BITS_PER_SAMPLE, bands);
        int format = uniformSampleTag(SAMPLE_FORMAT, bands);
        if (mask) {
            if (bits != 1 || format != 1 || bands != 1 || (photo != 4 && photo != 1)
                    || fields.containsKey(EXTRA_SAMPLES) || fields.containsKey(NODATA)
                    || scalar(PREDICTOR, 1, false) != 1) throw new IOException("Invalid 1-bit TIFF mask");
            bits = 8;
            photo = 1;
        }
        SampleType sampleType;
        try {
            sampleType = SampleType.fromTiff(bits, format);
        } catch (IOException unsupported) {
            throw new UnsupportedImage(unsupported.getMessage());
        }
        if (scalar(ORIENTATION, 1, false) != 1 || scalar(FILL_ORDER, 1, false) != 1) {
            throw new UnsupportedImage("Unsupported TIFF orientation or fill order");
        }
        int planar = (int) scalar(PLANAR_CONFIGURATION, 1, false);
        if (planar != 1 && planar != 2) {
            throw new IOException("Invalid TIFF planar configuration");
        }
        int compression = (int) scalar(COMPRESSION, 1, false);
        TiffCompression codec = TiffCompression.fromTag(compression);
        if (codec == null) {
            throw new UnsupportedImage("Unsupported TIFF compression: " + compression);
        }
        JpegDecoder.Settings jpeg = null;
        if (codec == TiffCompression.JPEG) {
            if (bands != 3 || sampleType != SampleType.UInt8 || planar != 1 || (photo != 2 && photo != 6)
                    || fields.containsKey(NODATA) || fields.containsKey(EXTRA_SAMPLES)) {
                throw new UnsupportedImage("JPEG requires interleaved UInt8 RGB or YCbCr without NoData or alpha");
            }
            jpeg = jpegSettings(photo == 6);
            photo = 2; // The sample API always returns RGB.
        }
        RasterMetadata.Alpha alpha = alpha(photo, bands, sampleType);
        int predictor = (int) scalar(PREDICTOR, 1, false);
        if (!codec.supports(predictor, sampleType)) {
            throw new UnsupportedImage("Unsupported TIFF predictor for sample type or compression: " + predictor);
        }

        boolean tiled = fields.containsKey(TILE_WIDTH) || fields.containsKey(TILE_HEIGHT)
                || fields.containsKey(TILE_OFFSETS) || fields.containsKey(TILE_BYTE_COUNTS);
        int blockWidth = width;
        int blockHeight;
        if (tiled) {
            if (fields.containsKey(STRIP_OFFSETS) || fields.containsKey(ROWS_PER_STRIP) || fields.containsKey(STRIP_BYTE_COUNTS)) {
                throw new IOException("Conflicting TIFF strip and tile tags");
            }
            blockWidth = dimension(scalar(TILE_WIDTH, -1, true), "tile width");
            blockHeight = dimension(scalar(TILE_HEIGHT, -1, true), "tile height");
            if (blockWidth % 16 != 0 || blockHeight % 16 != 0) {
                throw new IOException("TIFF tile dimensions must be multiples of 16");
            }
        } else {
            long rows = scalar(ROWS_PER_STRIP, 0xffff_ffffL, true);
            blockHeight = dimension(Math.min(rows, height), "rows per strip");
        }

        if (jpeg != null && (blockWidth > 65535 || blockHeight > 65535
                || !tiled && blockHeight < height && blockHeight % (8 * jpeg.v()) != 0)) {
            throw new UnsupportedImage("Invalid JPEG block dimensions");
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
        Field offsets = blockTable(tiled ? TILE_OFFSETS : STRIP_OFFSETS, blockCount);
        Field counts = blockTable(tiled ? TILE_BYTE_COUNTS : STRIP_BYTE_COUNTS, blockCount);

        if (mask) {
            // Bit-packed rows have byte padding. Reuse the byte window decoder.
            width = Math.ceilDiv(width, 8);
            blockWidth = Math.ceilDiv(blockWidth, 8);
        }
        GeoKeys keys = geoKeys();
        var rasterType = switch (keys.shortValue(GeoKeys.RASTER).orElse(
                inheritedType == RasterMetadata.RasterType.PixelIsPoint ? 2 : 1)) {
            case 1 -> RasterMetadata.RasterType.PixelIsArea;
            case 2 -> RasterMetadata.RasterType.PixelIsPoint;
            default -> throw new IOException("Unsupported GeoTIFF raster type: " + keys.shortValue(GeoKeys.RASTER).getAsInt());
        };
        var metadata = new RasterMetadata(width, height, sampleType, photo, alpha, keys, rasterType,
                geoReference(width, height, rasterType), noData(sampleType), bandMetadata(bands));
        var storage = new RasterReader.Storage(order, bigTiff, compression, predictor, planar, tiled,
                blockWidth, blockHeight);
        return new Image(metadata, storage, offsets, counts, jpeg);
    }

    private JpegDecoder.Settings jpegSettings(boolean ycbcr) throws IOException {
        int h = ycbcr ? 2 : 1, v = h;
        Field sampling = fields.get(YCBCR_SUBSAMPLING);
        if (sampling != null) {
            var values = shortValues(sampling, 2, YCBCR_SUBSAMPLING);
            h = values.getShort();
            v = values.getShort();
        }
        if (!(h == 1 && v == 1 || ycbcr && h == 2 && (v == 1 || v == 2))
                || scalar(YCBCR_POSITIONING, 1, false) != 1) {
            throw new UnsupportedImage("Unsupported JPEG chroma sampling or positioning");
        }
        if (ycbcr) {
            requireRationals(YCBCR_COEFFICIENTS, 1000, 299, 587, 114);
            requireRationals(REFERENCE_BLACK_WHITE, 1, 0, 255, 128, 255, 128, 255);
        } else {
            requireRationals(REFERENCE_BLACK_WHITE, 1, 0, 255, 0, 255, 0, 255);
        }
        Field tables = fields.get(JPEG_TABLES);
        if (tables != null && tables.type != UNDEFINED) throw new IOException("Invalid JPEGTables type");
        return new JpegDecoder.Settings(ycbcr, h, v, tables == null ? new JpegDecoder.Tables()
                : JpegDecoder.tables(new TiffInput(file, tables.position, tables.count)));
    }

    private void requireRationals(int tag, int divisor, int... values) throws IOException {
        Field field = fields.get(tag);
        if (field == null) return;
        if (field.type != RATIONAL || field.count != values.length) throw new IOException("Invalid TIFF tag " + tag);
        var data = readAt(field.position, 8 * values.length);
        for (int value : values) {
            long n = Integer.toUnsignedLong(data.getInt()), d = Integer.toUnsignedLong(data.getInt());
            if (d == 0 || n * divisor != d * value) throw new UnsupportedImage("Unsupported JPEG TIFF tag " + tag);
        }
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
                throw new UnsupportedImage("Mixed TIFF sample types in tag " + tag);
            }
        }
        return first;
    }

    private RasterMetadata.Alpha alpha(int photo, int bands, SampleType type) throws IOException {
        if ((photo != 0 && photo != 1 && photo != 2)
                || (photo == 2 && (type != SampleType.UInt8 || bands < 3 || bands > 4))) {
            throw new UnsupportedImage("Unsupported TIFF photometric interpretation or RGB layout: " + photo);
        }
        Field field = fields.get(EXTRA_SAMPLES);
        if (field != null) {
            ByteBuffer values = shortValues(field, bands - (photo == 2 ? 3 : 1), EXTRA_SAMPLES);
            while (values.hasRemaining()) {
                int value = Short.toUnsignedInt(values.getShort());
                if (value == 0) continue;
                if (photo == 2 && (value == 1 || value == 2)) {
                    return value == 1 ? RasterMetadata.Alpha.ASSOCIATED : RasterMetadata.Alpha.UNASSOCIATED;
                }
                throw new UnsupportedImage("Unsupported TIFF extra sample interpretation: " + value);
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

    private GeoKeys geoKeys() throws IOException {
        Field directory = geoField(GeoKeys.DIRECTORY, SHORT);
        Field doubles = geoField(GeoKeys.DOUBLES, DOUBLE);
        Field ascii = geoField(GeoKeys.ASCII, ASCII);
        if (directory == null && (doubles != null || ascii != null)) {
            throw new IOException("GeoTIFF parameters without a GeoKey directory");
        }
        int maxIndex = 2 * 0xffff;
        short[] shorts = new short[directory == null ? 0 : (int) Math.min(directory.count, 4 + 4 * 0xffff)];
        double[] values = new double[doubles == null ? 0 : (int) Math.min(doubles.count, maxIndex)];
        if (shorts.length != 0) {
            readAt(directory.position, shorts.length * Short.BYTES).asShortBuffer().get(shorts);
        }
        if (values.length != 0) {
            readAt(doubles.position, values.length * Double.BYTES).asDoubleBuffer().get(values);
        }
        String text = "";
        if (ascii != null) {
            if (readAt(ascii.position + ascii.count - 1, 1).get() != 0) {
                throw new IOException("Unterminated GeoTIFF ASCII parameters");
            }
            byte[] bytes = readAt(ascii.position, (int) Math.min(ascii.count - 1, maxIndex)).array();
            for (byte value : bytes) {
                if (value <= 0) throw new IOException("Invalid GeoTIFF ASCII parameters");
            }
            text = new String(bytes, StandardCharsets.US_ASCII);
        }
        return GeoKeys.of(shorts, values, text);
    }

    private Optional<RasterMetadata.GeoReference> geoReference(int width, int height,
            RasterMetadata.RasterType rasterType) throws IOException {
        Field scale = geoField(PIXEL_SCALE, DOUBLE);
        Field tie = geoField(TIEPOINT, DOUBLE);
        Field transformation = geoField(MODEL_TRANSFORMATION, DOUBLE);
        if (transformation != null) {
            if (scale != null || tie != null || transformation.count != 16) {
                throw new IOException("Conflicting or incomplete GeoTIFF ModelTransformationTag 34264");
            }
            var matrix = readAt(transformation.position, 16 * Double.BYTES).asDoubleBuffer();
            for (int i = 0; i < 16; i++) {
                double value = matrix.get(i);
                if (!Double.isFinite(value) || switch (i) {
                    case 0, 3, 5, 7, 10, 11 -> false;
                    case 15 -> value != 1;
                    default -> value != 0;
                }) {
                    throw new IOException("Unsupported GeoTIFF north-up ModelTransformationTag 34264");
                }
            }
            return Optional.of(grid(width, height, rasterType, matrix.get(3), matrix.get(7),
                    matrix.get(0), matrix.get(5), matrix.get(10), matrix.get(11)));
        }
        if (scale == null && tie == null) {
            return Optional.empty();
        }
        if (scale == null || scale.count != 3 || tie == null || tie.count % 6 != 0) {
            throw new IOException("GeoTIFF requires a pixel scale and complete tiepoints");
        }

        ByteBuffer scales = readAt(scale.position, 24);
        double dx = scales.getDouble();
        double dy = -scales.getDouble();
        double scaleZ = scales.getDouble();
        if (!(dx > 0 && dy < 0 && Double.isFinite(dx) && Double.isFinite(dy)
                && Double.isFinite(scaleZ))) {
            throw new IOException("Unsupported GeoTIFF pixel scale for a north-up raster");
        }

        var point = ByteBuffer.allocate(48).order(order);
        double west = 0;
        double north = 0;
        double offsetZ = 0;
        double anchorX = 0;
        double anchorY = 0;
        double anchorZ = 0;
        for (long i = 0; i < tie.count; i += 6) {
            point.clear();
            file.readFully(tie.position + i * 8, point);
            double col = point.getDouble();
            double row = point.getDouble();
            double rasterZ = point.getDouble();
            double x = point.getDouble();
            double y = point.getDouble();
            double modelZ = point.getDouble();
            double pointWest = Math.fma(-col, dx, x);
            double pointNorth = Math.fma(-row, dy, y);
            double pointZ = Math.fma(-rasterZ, scaleZ, modelZ);
            if (!(Double.isFinite(pointWest) && Double.isFinite(pointNorth)
                    && Double.isFinite(pointZ))) {
                throw new IOException("Non-finite GeoTIFF tiepoint or origin");
            }
            if (i == 0) {
                west = pointWest;
                north = pointNorth;
                offsetZ = pointZ;
                anchorX = x;
                anchorY = y;
                anchorZ = modelZ;
            } else if (!sameOrigin(west, pointWest, anchorX, x) || !sameOrigin(north, pointNorth, anchorY, y)
                    || !sameOrigin(offsetZ, pointZ, anchorZ, modelZ)) {
                throw new IOException("Conflicting GeoTIFF tiepoints");
            }
        }
        return Optional.of(grid(width, height, rasterType, west, north, dx, dy, scaleZ, offsetZ));
    }

    static RasterMetadata.GeoReference grid(int width, int height, RasterMetadata.RasterType rasterType,
            double west, double north, double dx, double dy, double scaleZ, double offsetZ) throws IOException {
        if (rasterType == RasterMetadata.RasterType.PixelIsPoint) {
            west = Math.fma(-0.5, dx, west);
            north = Math.fma(-0.5, dy, north);
        }
        double east = Math.fma(width, dx, west);
        double south = Math.fma(height, dy, north);
        if (!(dx > 0 && dy < 0 && Double.isFinite(west) && Double.isFinite(north)
                && Double.isFinite(east) && Double.isFinite(south) && east > west && north > south
                && Double.isFinite(scaleZ) && Double.isFinite(offsetZ))) {
            throw new IOException("GeoTIFF raster extent is not representable");
        }
        return new RasterMetadata.GeoReference(west, north, east, south, dx, dy, scaleZ, offsetZ);
    }

    private static boolean sameOrigin(double first, double other, double firstModel, double otherModel) {
        // Rounded model coordinates can nearly cancel when translated to the grid origin.
        double tolerance = 0.5 * (Math.ulp(firstModel) + Math.ulp(otherModel) + Math.ulp(first) + Math.ulp(other));
        return Math.abs(first - other) <= tolerance;
    }

    private OptionalDouble noData(SampleType type) throws IOException {
        Field field = geoField(NODATA, ASCII);
        if (field == null) {
            return OptionalDouble.empty();
        }
        // GDAL writes a single floating-point number, with at most 18 significant digits.
        if (field.count < 2 || field.count > 128) {
            throw new IOException("Invalid GDAL_NODATA length");
        }
        return OptionalDouble.of(type.parseNoData(asciiTag(field, NODATA)));
    }

    private List<RasterMetadata.BandMetadata> bandMetadata(int bands) throws IOException {
        Field field = geoField(GDAL_METADATA, ASCII);
        if (field == null) return GdalMetadata.read(null, bands);
        if (readAt(field.position + field.count - 1, 1).get() != 0) {
            throw new IOException("Unterminated TIFF tag " + GDAL_METADATA);
        }
        return GdalMetadata.read(new TiffInput(file, field.position, field.count - 1), bands);
    }

    private String asciiTag(Field field, int tag) throws IOException {
        byte[] bytes = readAt(field.position, (int) field.count).array();
        if (bytes[bytes.length - 1] != 0) {
            throw new IOException("Unterminated TIFF tag " + tag);
        }
        for (int i = 0; i < bytes.length - 1; i++) {
            if (bytes[i] == 0) throw new IOException("Embedded NUL in TIFF tag " + tag);
        }
        return new String(bytes, 0, bytes.length - 1, StandardCharsets.UTF_8);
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
        file.readFully(position, buffer);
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

}
