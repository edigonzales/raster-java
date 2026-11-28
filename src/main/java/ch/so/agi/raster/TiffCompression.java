package ch.so.agi.raster;

/** Lossless TIFF compression supported by the reader and writer. */
public enum TiffCompression {
    NONE(1), LZW(5), DEFLATE(8), ZSTD(50000);

    private final int tag;

    TiffCompression(int tag) {
        this.tag = tag;
    }

    public int tag() {
        return tag;
    }

    static TiffCompression fromTag(int tag) {
        return switch (tag) {
            case 1 -> NONE;
            case 5 -> LZW;
            case 8, 32946 -> DEFLATE;
            case 50000 -> ZSTD;
            default -> null;
        };
    }

    boolean supports(int predictor, SampleType type) {
        return predictor == 1 || (this != NONE && predictor == (type.floatingPoint() ? 3 : 2));
    }
}
