package ch.so.agi.raster;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.Locale;

/** The TIFF sample representation, before any NoData or scale/offset interpretation. */
public enum SampleType {
    /** Unsigned 8-bit integer. */
    UInt8(1, 1),
    /** Signed 8-bit integer. */
    Int8(1, 2),
    /** Unsigned 16-bit integer. */
    UInt16(2, 1),
    /** Signed 16-bit integer. */
    Int16(2, 2),
    /** Unsigned 32-bit integer. */
    UInt32(4, 1),
    /** Signed 32-bit integer. */
    Int32(4, 2),
    /** Floating-point 32-bit IEEE 754 number. */
    Float32(4, 3),
    /** Floating-point 64-bit IEEE 754 number. */
    Float64(8, 3);

    private final int bytes;
    private final int format;

    SampleType(int bytes, int format) {
        this.bytes = bytes;
        this.format = format;
    }

    /** {@return byte width of one raw sample} */
    public int bytes() {
        return bytes;
    }

    /** {@return true for Float32 or Float64} */
    public boolean floatingPoint() {
        return format == 3;
    }

    int tiffFormat() {
        return format;
    }

    double parseNoData(String text) throws IOException {
        String value = text.strip().toLowerCase(Locale.ROOT);
        try {
            if (!floatingPoint()) {
                long sentinel = new BigDecimal(value).longValueExact();
                long min = switch (this) {
                    case Int8 -> Byte.MIN_VALUE;
                    case Int16 -> Short.MIN_VALUE;
                    case Int32 -> Integer.MIN_VALUE;
                    default -> 0;
                };
                int bits = bytes * Byte.SIZE;
                long max = ((1L << bits) - 1) + min;
                if (sentinel < min || sentinel > max) throw new NumberFormatException(value);
                return sentinel;
            }
            return switch (value) {
                case "nan", "+nan", "-nan" -> Double.NaN;
                case "inf", "+inf", "infinity", "+infinity" -> Double.POSITIVE_INFINITY;
                case "-inf", "-infinity" -> Double.NEGATIVE_INFINITY;
                default -> {
                    if (!value.matches("[+-]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:e[+-]?[0-9]+)?")) {
                        throw new NumberFormatException(value);
                    }
                    double number = this == Float32 ? Float.parseFloat(value) : Double.parseDouble(value);
                    if (!Double.isFinite(number)) {
                        throw new NumberFormatException(value);
                    }
                    yield number;
                }
            };
        } catch (NumberFormatException | ArithmeticException e) {
            throw new IOException("Invalid GDAL_NODATA value for " + this, e);
        }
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
