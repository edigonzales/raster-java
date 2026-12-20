package ch.so.agi.raster;

import ch.so.agi.crs.GeoKeys;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;

/**
 * Immutable description of the pixels of a raster. For computed data use
 * {@link #numeric(RasterGrid, SampleType, OptionalDouble, List)}. Physical
 * storage of a file is available separately from {@link RasterReader#storage()}.
 *
 * @param width number of columns
 * @param height number of rows
 * @param sampleType raw representation shared by all bands
 * @param photometricInterpretation white-is-zero (0), black-is-zero (1) or RGB (2, including decoded JPEG/YCbCr)
 * @param alpha interpretation of the fourth RGB band
 * @param geoKeys original GeoTIFF keys, possibly empty
 * @param rasterType interpretation of pixels in model space
 * @param geoReference outer edges and steps, empty for pixel-only data
 * @param noData optional raw sentinel shared by all bands, possibly NaN
 * @param bands nonempty list in pixel order, copied on construction
 */
public record RasterMetadata(int width, int height, SampleType sampleType, int photometricInterpretation,
        Alpha alpha, GeoKeys geoKeys, RasterType rasterType, Optional<GeoReference> geoReference,
        OptionalDouble noData, List<BandMetadata> bands) {

    /**
     * Creates a description with explicit colour and pixel conventions.
     * The writer checks TIFF-specific constraints before publication.
     * @throws IllegalArgumentException for empty raster dimensions or band list
     */
    public RasterMetadata {
        Objects.requireNonNull(sampleType);
        Objects.requireNonNull(alpha);
        Objects.requireNonNull(geoKeys);
        Objects.requireNonNull(rasterType);
        Objects.requireNonNull(geoReference);
        Objects.requireNonNull(noData);
        bands = List.copyOf(bands);
        if (width <= 0 || height <= 0 || bands.isEmpty()) {
            throw new IllegalArgumentException("Raster dimensions and band count must be positive");
        }
    }

    /**
     * Describes computed numeric bands on a north-up grid. The raster type
     * defaults to PixelIsArea when the grid has no explicit convention.
     * @param grid geometry and GeoKeys of the result
     * @param type raw sample type shared by all bands
     * @param noData optional raw sentinel, which must be exactly representable when written
     * @param bands nonempty band descriptions in pixel order
     * @return metadata for a numeric raster
     * @throws IllegalArgumentException for an unsupported pixel convention or no bands
     */
    public static RasterMetadata numeric(RasterGrid grid, SampleType type, OptionalDouble noData,
            List<BandMetadata> bands) {
        var convention = switch (grid.geoKeys().shortValue(GeoKeys.RASTER).orElse(1)) {
            case 1 -> RasterType.PixelIsArea;
            case 2 -> RasterType.PixelIsPoint;
            default -> throw new IllegalArgumentException("Unsupported GeoTIFF raster type");
        };
        return new RasterMetadata(grid.width(), grid.height(), type, 1, Alpha.NONE, grid.geoKeys(),
                convention, Optional.of(grid.reference()), noData, bands);
    }

    /**
     * Describes computed numeric bands without georeferencing.
     * @param width number of columns
     * @param height number of rows
     * @param type raw sample type shared by all bands
     * @param noData optional raw sentinel, which must be exactly representable when written
     * @param bands nonempty band descriptions in pixel order
     * @return metadata for a pixel-only raster
     * @throws IllegalArgumentException for empty dimensions or no bands
     */
    public static RasterMetadata numeric(int width, int height, SampleType type, OptionalDouble noData,
            List<BandMetadata> bands) {
        return new RasterMetadata(width, height, type, 1, Alpha.NONE, GeoKeys.EMPTY,
                RasterType.PixelIsArea, Optional.empty(), noData, bands);
    }

    RasterMetadata withGrid(int width, int height, Optional<GeoReference> reference,
            SampleType type, OptionalDouble sentinel) {
        return new RasterMetadata(width, height, type, photometricInterpretation, alpha, geoKeys,
                rasterType, reference, sentinel, bands);
    }

    /** {@return number of samples in one pixel} */
    public int bandCount() {
        return bands.size();
    }

    /** {@return horizontal EPSG code declared by the keys, if any} */
    public OptionalInt horizontalEpsg() {
        return geoKeys.horizontalEpsg();
    }

    /**
     * {@return whether it equals the declared sentinel, treating all NaNs as equal}
     * @param sample raw value
     */
    public boolean isNoData(double sample) {
        if (noData.isEmpty()) return false;
        double sentinel = noData.getAsDouble();
        return Double.isNaN(sentinel) ? Double.isNaN(sample) : sample == sentinel;
    }

    /**
     * {@return true for finite values other than the declared sentinel}
     * @param sample raw value
     */
    public boolean isValidSample(double sample) {
        return Double.isFinite(sample) && !isNoData(sample);
    }

    /** Pixel convention before normalisation to outer edges. */
    public enum RasterType {
        /** Each pixel covers its cell. */
        PixelIsArea,
        /** Each sample represents a point at the cell centre. */
        PixelIsPoint
    }

    /**
     * Explicit GDAL band metadata. Reads and raster operations retain raw values.
     * @param description optional band label
     * @param scale optional multiplier for conversion to physical values
     * @param offset optional additive term after scaling
     * @param unit optional unit of the band, independent of the CRS
     * @param colorInterpretation optional GDAL override of the TIFF colour model
     */
    public record BandMetadata(Optional<String> description, OptionalDouble scale, OptionalDouble offset,
                               Optional<String> unit, Optional<String> colorInterpretation) {
        /** A band with no explicit GDAL properties. */
        public static final BandMetadata EMPTY = new BandMetadata(Optional.empty(), OptionalDouble.empty(),
                OptionalDouble.empty(), Optional.empty(), Optional.empty());

        /**
         * Describes a band without an explicit unit or colour role.
         * @param description optional label
         * @param scale optional multiplier
         * @param offset optional term added after scaling
         */
        public BandMetadata(Optional<String> description, OptionalDouble scale, OptionalDouble offset) {
            this(description, scale, offset, Optional.empty(), Optional.empty());
        }
    }

    /** A declared alpha sample is the fourth RGB band (index 3). */
    public enum Alpha {
        /** No declared alpha sample. */
        NONE,
        /** Colour values are premultiplied by alpha. */
        ASSOCIATED,
        /** Colour values are independent of alpha. */
        UNASSOCIATED
    }

    /**
     * Pixel geometry in model coordinates. Use {@link RasterGrid} to validate
     * dimensions and coordinate precision for sampling and resampling.
     * @param west left outer edge
     * @param north top outer edge
     * @param east right outer edge
     * @param south bottom outer edge
     * @param stepX positive column step
     * @param stepY negative row step
     * @param scaleZ multiplier of raster K in the model Z mapping
     * @param offsetZ model Z at raster K zero
     */
    public record GeoReference(
            double west, double north, double east, double south, double stepX, double stepY,
            double scaleZ, double offsetZ) {
        /**
         * Creates a two-dimensional reference with zero Z scale and offset.
         * @param west left outer edge
         * @param north top outer edge
         * @param east right outer edge
         * @param south bottom outer edge
         * @param stepX positive column step
         * @param stepY negative row step
         */
        public GeoReference(double west, double north, double east, double south, double stepX, double stepY) {
            this(west, north, east, south, stepX, stepY, 0, 0);
        }

        /**
         * {@return model X at the cell centre, extrapolated outside the grid}
         * @param column zero-based column
         */
        public double centerX(int column) {
            return Math.fma(column + 0.5, stepX, west);
        }

        /**
         * {@return model Y at the cell centre, extrapolated outside the grid}
         * @param row zero-based row
         */
        public double centerY(int row) {
            return Math.fma(row + 0.5, stepY, north);
        }
    }
}
