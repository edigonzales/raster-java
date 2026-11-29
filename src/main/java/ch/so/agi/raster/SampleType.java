package ch.so.agi.raster;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.Locale;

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
