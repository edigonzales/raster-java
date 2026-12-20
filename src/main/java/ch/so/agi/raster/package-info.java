/**
 * Window-based access to numeric TIFF, BigTIFF and cloud optimized GeoTIFF.
 * Use {@link ch.so.agi.raster.RasterReader} in a try-with-resources block.
 * Keep it open while consuming views from {@link ch.so.agi.raster.RasterOperations}.
 * For computed tiles combine {@link ch.so.agi.raster.RasterMetadata} with
 * {@link ch.so.agi.raster.RasterWriter.Tiles}.
 *
 * <p>Pixel and band indices start at zero. The origin is the upper left
 * outer corner for both area and point samples. Model X increases to the
 * right and Y decreases downwards. The library does not reproject coordinates.
 *
 * <p>Reads support strips and tiles in either byte order, interleaved or
 * separate, with one common {@link ch.so.agi.raster.SampleType} for all bands.
 * Colour support is limited to UInt8 RGB with an optional fourth sample.
 * See {@link ch.so.agi.raster.TiffCompression} for codecs. Rotated grids,
 * internal masks and palettes are unsupported. Baseline JPEG is limited to
 * interleaved three-band UInt8 RGB or YCbCr without NoData. YCbCr is decoded
 * to RGB. JPEG output is always lossy and requires explicit selection. A small window still
 * requires decoding each intersected compressed block through its end.
 */
package ch.so.agi.raster;
