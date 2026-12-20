package ch.so.agi.raster;

import static ch.so.agi.raster.TiffTags.*;

import ch.so.agi.crs.GeoKeys;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.OptionalDouble;
import java.util.TreeMap;

/** IFDs and external values before tile data, adapted from the MIT-licensed Hop CogTiff. */
final class TiffLayout {
    static final long CLASSIC_LIMIT = 1L << Integer.SIZE;
    private static final ByteOrder ORDER = ByteOrder.LITTLE_ENDIAN;

    record Shape(int width, int height, int across, int down) {
        static Shape of(int width, int height, RasterWriter.Options options) {
            return new Shape(width, height, ceil(width, options.tileWidth()), ceil(height, options.tileHeight()));
        }

        private static int ceil(int size, int block) {
            return 1 + (size - 1) / block;
        }

        long tiles() {
            return (long) across * down;
        }
    }

    private record Field(int type, long count, ByteBuffer value) {}
    private record Entry(int tag, Field field, long position) {}
    record Directory(long offset, List<Entry> entries, long offsetsAt, long countsAt, Shape shape) {}

    final boolean big;
    final boolean masked;
    final long dataStart;
    final List<Directory> directories;
    private final int word;
    private final ByteBuffer index;

    TiffLayout(List<Shape> shapes, RasterMetadata metadata, RasterWriter.Options options,
            boolean big, boolean includeMetadata, boolean masked) throws IOException {
        this.masked = masked;
        this.big = big;
        word = big ? Long.BYTES : Integer.BYTES;
        index = ByteBuffer.allocate(word).order(ORDER);
        var fields = new ArrayList<TreeMap<Integer, Field>>(shapes.size());
        for (int level = 0; level < shapes.size(); level++) {
            fields.add(fields(shapes.get(level), metadata, options, level != 0, includeMetadata));
        }

        if (masked) {
            for (int level = 0; level < shapes.size(); level++) {
                var shape = shapes.get(level);
                var mask = new TreeMap<Integer, Field>();
                mask.put(NEW_SUBFILE_TYPE, integer(level == 0 ? 4 : 5));
                mask.put(IMAGE_WIDTH, integer(shape.width));
                mask.put(IMAGE_HEIGHT, integer(shape.height));
                mask.put(BITS_PER_SAMPLE, repeated(1, 1));
                mask.put(SAMPLES_PER_PIXEL, repeated(1, 1));
                mask.put(PLANAR_CONFIGURATION, repeated(1, 1));
                mask.put(PHOTOMETRIC, repeated(4, 1));
                mask.put(COMPRESSION, repeated(8, 1));
                mask.put(TILE_WIDTH, integer(options.tileWidth()));
                mask.put(TILE_HEIGHT, integer(options.tileHeight()));
                mask.put(TILE_OFFSETS, new Field(big ? LONG8 : LONG, shape.tiles(), null));
                mask.put(TILE_BYTE_COUNTS, new Field(big ? LONG8 : LONG, shape.tiles(), null));
                fields.add(mask);
            }
        }
        long nextIfd = big ? 16 : 8;
        long values = nextIfd;
        for (var entries : fields) values = add(values, ifdBytes(entries.size()));
        var planned = new ArrayList<Directory>(shapes.size());
        for (int level = 0; level < fields.size(); level++) {
            var map = fields.get(level);
            var entries = new ArrayList<Entry>(map.size());
            long offsetsAt = 0;
            long countsAt = 0;
            long slot = nextIfd + (big ? 8 : 2) + 4 + word;
            for (var item : map.entrySet()) {
                Field field = item.getValue();
                long size = field.value == null ? field.count * word : field.value.remaining();
                long position = slot;
                if (size > word) {
                    position = align(values);
                    values = add(position, size);
                }
                int tag = item.getKey();
                if (tag == TILE_OFFSETS) offsetsAt = position;
                if (tag == TILE_BYTE_COUNTS) countsAt = position;
                entries.add(new Entry(tag, field, position));
                slot += 4L + 2L * word;
            }
            planned.add(new Directory(nextIfd, entries, offsetsAt, countsAt, shapes.get(level % shapes.size())));
            nextIfd += ifdBytes(entries.size());
        }
        directories = List.copyOf(planned);
        dataStart = align(values);
    }

    Directory maskFor(Directory image) {
        return masked ? directories.get(directories.size() / 2 + directories.indexOf(image)) : null;
    }

    private long align(long offset) throws IOException {
        return add(offset, word - 1) & -word;
    }

    long upperBound(int tile) {
        long position = dataStart;
        for (var directory : directories) {
            long count = directory.shape.tiles();
            if (count > (Long.MAX_VALUE - position) / tile) return Long.MAX_VALUE;
            position += count * tile;
        }
        return position;
    }

    private int ifdBytes(int entries) {
        return (big ? 8 : 2) + entries * (4 + 2 * word) + word;
    }

    void writeFront(FileChannel output) throws IOException {
        ByteBuffer header = ByteBuffer.allocate(big ? 16 : 8).order(ORDER);
        header.putShort((short) 0x4949).putShort((short) (big ? 43 : 42));
        if (big) header.putShort((short) word).putShort((short) 0);
        number(header, directories.getFirst().offset);
        write(output, 0, header.flip());

        for (int i = 0; i < directories.size(); i++) {
            Directory directory = directories.get(i);
            ByteBuffer ifd = ByteBuffer.allocate(ifdBytes(directory.entries.size())).order(ORDER);
            if (big) ifd.putLong(directory.entries.size());
            else ifd.putShort((short) directory.entries.size());
            long slot = directory.offset + ifd.position() + 4 + word;
            for (Entry entry : directory.entries) {
                var field = entry.field;
                ifd.putShort((short) entry.tag).putShort((short) field.type);
                number(ifd, field.count);
                if (entry.position != slot) {
                    number(ifd, entry.position);
                    if (field.value != null) write(output, entry.position, field.value.duplicate());
                } else {
                    int end = ifd.position() + word;
                    if (field.value != null) ifd.put(field.value.duplicate());
                    ifd.position(end);
                }
                slot += 4L + 2L * word;
            }
            number(ifd, i + 1 < directories.size() ? directories.get(i + 1).offset : 0);
            write(output, directory.offset, ifd.flip());
        }
    }

    long writeTile(FileChannel output, Directory directory, long tile, long offset, ByteBuffer data) throws IOException {
        int size = data.remaining();
        long end = add(offset, size);
        checkEnd(end);
        write(output, offset, data);
        writeIndex(output, directory, tile, offset, size);
        return end;
    }

    void writeIndex(FileChannel output, Directory directory, long tile, long offset, long size) throws IOException {
        index.clear();
        number(index, size == 0 ? 0 : offset);
        write(output, directory.offsetsAt + tile * word, index.flip());
        index.clear();
        number(index, size);
        write(output, directory.countsAt + tile * word, index.flip());
    }

    long tileSize(TiffSource store, Directory directory, long tile) throws IOException {
        store.readFully(directory.countsAt + tile * word, index.clear());
        return big ? index.getLong() : Integer.toUnsignedLong(index.getInt());
    }

    void checkEnd(long end) throws IOException {
        if (!big && end > CLASSIC_LIMIT) throw new IOException("Classic TIFF cannot address the output; choose BigTIFF");
    }

    private void number(ByteBuffer output, long value) throws IOException {
        if (!big && value >= CLASSIC_LIMIT) throw new IOException("Classic TIFF field exceeds uint32");
        if (big) output.putLong(value);
        else output.putInt((int) value);
    }

    static long add(long first, long second) throws IOException {
        if (second < 0 || first > Long.MAX_VALUE - second) throw new IOException("TIFF output exceeds file address space");
        return first + second;
    }

    private static void write(FileChannel file, long offset, ByteBuffer buffer) throws IOException {
        while (buffer.hasRemaining()) {
            int written = file.write(buffer, offset);
            if (written <= 0) throw new IOException("TIFF output made no progress at " + offset);
            offset += written;
        }
    }

    private TreeMap<Integer, Field> fields(Shape shape, RasterMetadata metadata, RasterWriter.Options options,
            boolean reduced, boolean includeMetadata) throws IOException {
        var fields = new TreeMap<Integer, Field>();
        if (reduced) fields.put(NEW_SUBFILE_TYPE, integer(1));
        fields.put(IMAGE_WIDTH, integer(shape.width));
        fields.put(IMAGE_HEIGHT, integer(shape.height));
        fields.put(BITS_PER_SAMPLE, repeated(metadata.sampleType().bytes() * Byte.SIZE, metadata.bandCount()));
        fields.put(COMPRESSION, repeated(options.compression().tag(), 1));
        if (options.compression() == TiffCompression.JPEG) {
            fields.put(PHOTOMETRIC, repeated(6, 1));
            fields.put(YCBCR_SUBSAMPLING, repeated(2, 2));
            fields.put(YCBCR_POSITIONING, repeated(1, 1));
            var reference = ByteBuffer.allocate(48).order(ORDER);
            for (int value : new int[]{0, 255, 128, 255, 128, 255}) reference.putInt(value).putInt(1);
            fields.put(REFERENCE_BLACK_WHITE, new Field(RATIONAL, 6, reference.flip()));
            var tables = JpegEncoder.tables(options.jpegQuality());
            fields.put(JPEG_TABLES, new Field(UNDEFINED, tables.remaining(), tables));
        } else {
            fields.put(PHOTOMETRIC, repeated(metadata.photometricInterpretation(), 1));
        }
        fields.put(SAMPLES_PER_PIXEL, repeated(metadata.bandCount(), 1));
        fields.put(PLANAR_CONFIGURATION, repeated(1, 1));
        if (options.predictor() != 1) fields.put(PREDICTOR, repeated(options.predictor(), 1));
        fields.put(TILE_WIDTH, integer(options.tileWidth()));
        fields.put(TILE_HEIGHT, integer(options.tileHeight()));
        fields.put(TILE_OFFSETS, new Field(big ? LONG8 : LONG, shape.tiles(), null));
        fields.put(TILE_BYTE_COUNTS, new Field(big ? LONG8 : LONG, shape.tiles(), null));
        int extras = metadata.bandCount() - (metadata.photometricInterpretation() == 2 ? 3 : 1);
        if (extras > 0) {
            int alpha = switch (metadata.alpha()) {
                case NONE -> 0;
                case ASSOCIATED -> 1;
                case UNASSOCIATED -> 2;
            };
            fields.put(EXTRA_SAMPLES, repeated(alpha, extras));
        }
        fields.put(SAMPLE_FORMAT, repeated(metadata.sampleType().tiffFormat(), metadata.bandCount()));
        if (includeMetadata && !reduced) geoTiffFields(fields, metadata);
        if ((includeMetadata || options.sparse()) && metadata.noData().isPresent()) {
            double sentinel = metadata.noData().getAsDouble();
            String text = Double.toString(sentinel);
            if (!metadata.noData().equals(OptionalDouble.of(metadata.sampleType().parseNoData(text)))) {
                throw new IOException("GDAL_NODATA is not representable in " + metadata.sampleType());
            }
            fields.put(NODATA, ascii(text.getBytes(StandardCharsets.US_ASCII)));
        }
        return fields;
    }

    private static void geoTiffFields(TreeMap<Integer, Field> fields, RasterMetadata metadata) throws IOException {
        int rasterType = metadata.geoKeys().shortValue(GeoKeys.RASTER).orElse(1);
        boolean point = metadata.rasterType() == RasterMetadata.RasterType.PixelIsPoint;
        if (rasterType != (point ? 2 : 1)) throw new IOException("GeoTIFF RasterType requires a matching GeoKey");
        if (metadata.geoReference().isPresent()) {
            var grid = metadata.geoReference().get();
            double x = point ? grid.centerX(0) : grid.west();
            double y = point ? grid.centerY(0) : grid.north();
            var written = TiffDirectory.grid(metadata.width(), metadata.height(), metadata.rasterType(),
                    x, y, grid.stepX(), grid.stepY(), grid.scaleZ(), grid.offsetZ());
            if (point && (grid.west() != written.west() || grid.north() != written.north())) {
                throw new IOException("PixelIsPoint tiepoint cannot encode the requested origin exactly");
            }
            if (!TiffDirectory.sameGrid(grid, written, metadata.width(), metadata.height())) {
                throw new IOException("Inconsistent GeoTIFF grid");
            }
            fields.put(PIXEL_SCALE, doubles(grid.stepX(), -grid.stepY(), grid.scaleZ()));
            fields.put(TIEPOINT, doubles(0, 0, 0, x, y, grid.offsetZ()));
        }
        var keys = metadata.geoKeys();
        short[] directory = keys.sortedDirectoryValues();
        if (directory.length != 0) {
            var value = ByteBuffer.allocate(directory.length * Short.BYTES).order(ORDER);
            value.asShortBuffer().put(directory);
            fields.put(GeoKeys.DIRECTORY, new Field(SHORT, directory.length, value));
        }
        double[] parameters = keys.parameterValues();
        if (parameters.length != 0) fields.put(GeoKeys.DOUBLES, doubles(parameters));
        if (!keys.asciiValues().isEmpty()) fields.put(GeoKeys.ASCII, ascii(keys.asciiValues().getBytes(StandardCharsets.US_ASCII)));
        byte[] bandXml = GdalMetadata.encode(metadata.bands());
        if (bandXml.length != 0) fields.put(GDAL_METADATA, ascii(bandXml));
    }

    private static Field integer(int value) {
        var bytes = ByteBuffer.allocate(Integer.BYTES).order(ORDER).putInt(value).flip();
        return new Field(LONG, 1, bytes);
    }

    private static Field repeated(int value, int count) {
        var bytes = ByteBuffer.allocate(count * Short.BYTES).order(ORDER);
        for (int i = 0; i < count; i++) bytes.putShort((short) value);
        return new Field(SHORT, count, bytes.flip());
    }

    private static Field doubles(double... values) {
        var bytes = ByteBuffer.allocate(values.length * Double.BYTES).order(ORDER);
        bytes.asDoubleBuffer().put(values);
        return new Field(DOUBLE, values.length, bytes);
    }

    private static Field ascii(byte[] text) {
        byte[] terminated = Arrays.copyOf(text, text.length + 1);
        return new Field(ASCII, terminated.length, ByteBuffer.wrap(terminated));
    }
}
