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
        int width, int height, ByteOrder byteOrder, int compression,
        boolean tiled, int blockWidth, int blockHeight,
        Map<Integer, Integer> geoKeys, OptionalInt horizontalEpsg,
        Optional<GeoReference> geoReference, OptionalDouble noData) {

    public RasterMetadata {
        geoKeys = Map.copyOf(geoKeys);
    }

    public int bandCount() {
        return 1;
    }

    public String sampleType() {
        return "Float32";
    }

    public int predictor() {
        return 1;
    }

    /**
     * PixelIsArea grid in model coordinates. West and north are the upper-left
     * pixel corner. East and south are the outside edges of the raster.
     * The X step is positive and the Y step is negative.
     */
    public record GeoReference(
            double west, double north, double east, double south, double stepX, double stepY) {}
}
