package ch.so.agi.raster;

import java.nio.ByteOrder;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;

/**
 * Metadata of the first TIFF image. GeoKeys contain scalar unsigned SHORT values,
 * keyed by GeoTIFF key ID. Compression is the original TIFF tag value.
 * NoData is metadata only and can be present with a NaN value.
 */
public record RasterMetadata(
        int width, int height, ByteOrder byteOrder, boolean bigTiff,
        int bandCount, SampleType sampleType, int compression, int predictor,
        int planarConfiguration, int photometricInterpretation, Alpha alpha,
        boolean tiled, int blockWidth, int blockHeight,
        Map<Integer, Integer> geoKeys, OptionalInt horizontalEpsg,
        Optional<GeoReference> geoReference, OptionalDouble noData) {

    public RasterMetadata {
        geoKeys = Map.copyOf(geoKeys);
    }

    /** For RGB, a declared alpha sample is the fourth band (index 3). */
    public enum Alpha {
        NONE, ASSOCIATED, UNASSOCIATED
    }

    /**
     * PixelIsArea grid in model coordinates. West and north are the upper-left
     * pixel corner. East and south are the outside edges of the raster.
     * The X step is positive and the Y step is negative.
     */
    public record GeoReference(
            double west, double north, double east, double south, double stepX, double stepY) {}
}
