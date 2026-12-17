package ch.so.agi.raster;

import java.nio.ByteOrder;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;

/**
 * Metadata of the first TIFF image. Compression is the original TIFF tag value.
 * NoData is metadata only and can be present with a NaN value.
 */
public record RasterMetadata(
        int width, int height, ByteOrder byteOrder, boolean bigTiff,
        int bandCount, SampleType sampleType, int compression, int predictor,
        int planarConfiguration, int photometricInterpretation, Alpha alpha,
        boolean tiled, int blockWidth, int blockHeight,
        GeoKeys geoKeys, RasterType rasterType, Optional<GeoReference> geoReference,
        OptionalDouble noData, List<BandMetadata> bands) {

    public RasterMetadata {
        bands = List.copyOf(bands);
    }

    public OptionalInt horizontalEpsg() {
        return geoKeys.horizontalEpsg();
    }

    public boolean isNoData(double sample) {
        if (noData.isEmpty()) return false;
        double sentinel = noData.getAsDouble();
        return Double.isNaN(sentinel) ? Double.isNaN(sample) : sample == sentinel;
    }

    public boolean isValidSample(double sample) {
        return Double.isFinite(sample) && !isNoData(sample);
    }

    public enum RasterType { PixelIsArea, PixelIsPoint }

    /** Explicit GDAL band metadata. Units describe band values, independently of the CRS.
     * Color interpretation is an optional GDAL override of the TIFF photometric layout.
     */
    public record BandMetadata(Optional<String> description, OptionalDouble scale, OptionalDouble offset,
                               Optional<String> unit, Optional<String> colorInterpretation) {
        public static final BandMetadata EMPTY = new BandMetadata(Optional.empty(), OptionalDouble.empty(),
                OptionalDouble.empty(), Optional.empty(), Optional.empty());

        public BandMetadata(Optional<String> description, OptionalDouble scale, OptionalDouble offset) {
            this(description, scale, offset, Optional.empty(), Optional.empty());
        }
    }

    /** For RGB, a declared alpha sample is the fourth band (index 3). */
    public enum Alpha {
        NONE, ASSOCIATED, UNASSOCIATED
    }

    /**
     * Pixel grid in model coordinates. West and north are the upper-left
     * pixel corner. East and south are the outside edges of the raster.
     * The X step is positive and the Y step is negative.
     * Model Z is raster K multiplied by scaleZ plus offsetZ.
     */
    public record GeoReference(
            double west, double north, double east, double south, double stepX, double stepY,
            double scaleZ, double offsetZ) {
        public GeoReference(double west, double north, double east, double south, double stepX, double stepY) {
            this(west, north, east, south, stepX, stepY, 0, 0);
        }

        public double centerX(int column) {
            return Math.fma(column + 0.5, stepX, west);
        }

        public double centerY(int row) {
            return Math.fma(row + 0.5, stepY, north);
        }
    }
}
