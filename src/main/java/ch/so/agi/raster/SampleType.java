package ch.so.agi.raster;

import java.io.IOException;

/** The TIFF sample representation, before any NoData or scale/offset interpretation. */
public enum SampleType {
    UInt8(1, 1), Int8(1, 2), UInt16(2, 1), Int16(2, 2),
    UInt32(4, 1), Int32(4, 2), Float32(4, 3), Float64(8, 3);

    private final int bytes;
    private final int format;

    SampleType(int bytes, int format) {
        this.bytes = bytes;
        this.format = format;
    }

    public int bytes() {
        return bytes;
    }

    public boolean floatingPoint() {
        return format == 3;
    }

    int tiffFormat() {
        return format;
    }

    static SampleType fromTiff(int bits, int format) throws IOException {
        for (SampleType type : values()) {
            if (type.bytes * Byte.SIZE == bits && type.format == format) {
                return type;
            }
        }
        throw new IOException("Unsupported TIFF sample type: " + bits + " bits, sample format " + format);
    }
}
