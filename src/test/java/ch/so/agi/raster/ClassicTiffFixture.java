package ch.so.agi.raster;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.TreeMap;
import java.util.zip.DeflaterOutputStream;

/** Small independent TIFF 6.0 directory encoder for targeted format and corruption cases. */
final class ClassicTiffFixture {
    private record Tag(int type, int count, byte[] data) {}

    private final ByteOrder order;
    private final TreeMap<Integer, Tag> tags = new TreeMap<>();
    private byte[][] blocks = {};
    private int blockOffsetsTag;

    ClassicTiffFixture(ByteOrder order, int width, int height) {
        this.order = order;
        longs(256, width).longs(257, height).shorts(258, 32).shorts(262, 1).shorts(339, 3);
    }

    ClassicTiffFixture strips(int rows, byte[]... blocks) {
        return longs(278, rows).blocks(273, 279, blocks);
    }

    ClassicTiffFixture tiles(int width, int height, byte[]... blocks) {
        return longs(322, width).longs(323, height).blocks(324, 325, blocks);
    }

    private ClassicTiffFixture blocks(int offsetTag, int countTag, byte[][] data) {
        blocks = data;
        blockOffsetsTag = offsetTag;
        int[] counts = new int[data.length];
        for (int i = 0; i < data.length; i++) {
            counts[i] = data[i].length;
        }
        longs(offsetTag, new int[data.length]);
        return longs(countTag, counts);
    }

    ClassicTiffFixture remove(int tag) {
        tags.remove(tag);
        return this;
    }

    ClassicTiffFixture shorts(int tag, int... values) {
        var bytes = ByteBuffer.allocate(values.length * 2).order(order);
        for (int value : values) {
            bytes.putShort((short) value);
        }
        return tag(tag, 3, values.length, bytes.array());
    }

    ClassicTiffFixture longs(int tag, int... values) {
        var bytes = ByteBuffer.allocate(values.length * 4).order(order);
        for (int value : values) {
            bytes.putInt(value);
        }
        return tag(tag, 4, values.length, bytes.array());
    }

    ClassicTiffFixture doubles(int tag, double... values) {
        var bytes = ByteBuffer.allocate(values.length * 8).order(order);
        for (double value : values) {
            bytes.putDouble(value);
        }
        return tag(tag, 12, values.length, bytes.array());
    }

    ClassicTiffFixture ascii(int tag, String value) {
        byte[] bytes = (value + "\0").getBytes(StandardCharsets.US_ASCII);
        return tag(tag, 2, bytes.length, bytes);
    }

    ClassicTiffFixture tag(int tag, int type, int count, byte... value) {
        tags.put(tag, new Tag(type, count, value));
        return this;
    }

    byte[] floats(float... samples) {
        var bytes = ByteBuffer.allocate(samples.length * 4).order(order);
        for (float sample : samples) {
            bytes.putFloat(sample);
        }
        return bytes.array();
    }

    static byte[] deflate(byte[] data) throws IOException {
        var bytes = new ByteArrayOutputStream();
        try (var stream = new DeflaterOutputStream(bytes)) {
            stream.write(data);
        }
        return bytes.toByteArray();
    }

    Path write(Path file) throws IOException {
        return Files.write(file, encode(8, true));
    }

    Path writeWithSubIfd(Path file, ClassicTiffFixture... descendants) throws IOException {
        var bytes = new ByteArrayOutputStream();
        ClassicTiffFixture current = this;
        int offset = 8;
        boolean header = true;
        for (ClassicTiffFixture child : descendants) {
            current.longs(330, 0);
            int childOffset = aligned(bytes.size() + current.encode(offset, header).length);
            current.longs(330, childOffset);
            bytes.writeBytes(current.encode(offset, header));
            if (bytes.size() < childOffset) bytes.write(0);
            current = child;
            offset = childOffset;
            header = false;
        }
        bytes.writeBytes(current.encode(offset, header));
        return Files.write(file, bytes.toByteArray());
    }

    private byte[] encode(int ifdOffset, boolean header) {
        int origin = header ? 0 : ifdOffset;
        int start = ifdOffset + 2 + tags.size() * 12 + 4;
        for (Tag tag : tags.values()) {
            if (tag.data.length > 4) {
                start += aligned(tag.data.length);
            }
        }
        int end = start;
        int[] offsets = new int[blocks.length];
        for (int i = 0; i < blocks.length; i++) {
            offsets[i] = end;
            end += blocks[i].length;
        }
        if (tags.containsKey(blockOffsetsTag)) {
            longs(blockOffsetsTag, offsets);
        }

        var bytes = ByteBuffer.allocate(end - origin).order(order);
        if (header) {
            byte marker = (byte) (order == ByteOrder.LITTLE_ENDIAN ? 'I' : 'M');
            bytes.put(marker).put(marker).putShort((short) 42).putInt(ifdOffset);
        }
        bytes.putShort((short) tags.size());
        int external = ifdOffset + 2 + tags.size() * 12 + 4;
        for (var entry : tags.entrySet()) {
            Tag tag = entry.getValue();
            bytes.putShort(entry.getKey().shortValue()).putShort((short) tag.type).putInt(tag.count);
            if (tag.data.length > 4) {
                bytes.putInt(external);
                bytes.put(external - origin, tag.data);
                external += aligned(tag.data.length);
            } else {
                int next = bytes.position() + 4;
                bytes.put(tag.data).position(next);
            }
        }
        bytes.putInt(0);
        bytes.position(start - origin);
        for (byte[] block : blocks) {
            bytes.put(block);
        }
        return bytes.array();
    }

    private static int aligned(int bytes) {
        return (bytes + 1) & ~1;
    }
}
