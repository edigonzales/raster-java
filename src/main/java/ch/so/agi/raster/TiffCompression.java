package ch.so.agi.raster;

/** TIFF compression supported by the reader and writer. */
public enum TiffCompression {
    /** Uncompressed, predictor 1 only. */
    NONE(1),
    /** TIFF LZW. */
    LZW(5),
    /** Lossy baseline JPEG for interleaved UInt8 RGB, written as YCbCr 4:2:0. */
    JPEG(7),
    /** Zlib-wrapped DEFLATE, also reading legacy tag 32946. */
    DEFLATE(8),
    /** One Zstandard frame per block with up to an 8 MiB window and no dictionary. */
    ZSTD(50000);

    private final int tag;

    TiffCompression(int tag) {
        this.tag = tag;
    }

    int tag() {
        return tag;
    }

    static TiffCompression fromTag(int tag) {
        return switch (tag) {
            case 1 -> NONE;
            case 5 -> LZW;
            case 7 -> JPEG;
            case 8, 32946 -> DEFLATE;
            case 50000 -> ZSTD;
            default -> null;
        };
    }

    boolean supports(int predictor, SampleType type) {
        return predictor == 1 || (this != NONE && this != JPEG && predictor == (type.floatingPoint() ? 3 : 2));
    }
}
