# Elevation samples

`HeightRaster.java` generates the synthetic plane. `solothurn.tif` is a lossless
290 × 242 pixel crop of [swissALTI3D 2025, tile 2607-1228](https://data.geo.admin.ch/ch.swisstopo.swissalti3d/swissalti3d_2025_2607-1228/swissalti3d_2025_2607-1228_0.5_2056_5728.tif)
at 0.5 m resolution. Source ©swisstopo. The [swisstopo terms of use](https://www.swisstopo.admin.ch/de/nutzungsbedingungen-kostenlose-geodaten-und-geodienste)
apply to this data. Keep the attribution with the data and figures.

The source file has SHA-256
`4025f005b7909fe7195024d2fc8a56bae9ed4f40b501d1a5569edb6b42d2603b`.
The crop was made once with Raster Java. Regenerating figures uses the
checked-in crop directly.

```sh
raster clip swissalti3d_2025_2607-1228_0.5_2056_5728.tif solothurn.tif --window 1100,300,290,242 --compression deflate
```


`lv95.wkt` is the horizontal CH1903+ / LV95 definition from the local
`RasterOperationsTest` fixture. It declares no vertical CRS.
