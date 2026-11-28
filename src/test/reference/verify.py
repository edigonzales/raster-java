#!/usr/bin/env python3
"""Compare the actual CLI and Java 21 library JAR with small GDAL-generated GeoTIFFs."""

import argparse
import math
import os
import struct
import subprocess
import tempfile
from pathlib import Path

from osgeo import gdal, osr

WIDTH, HEIGHT = 35, 37
ORIGIN = (2600000.25, 1200000.75)
STEP = (2.5, -1.25)
EPSG = 2056
FULL = (0, 0, WIDTH, HEIGHT)
CROSSING = (14, 15, 6, 19)
JAVA_SOURCE = Path(__file__).with_name("ReadRaster.java")


def create(path, options, nodata=None, georeferenced=True, point=False, rotated=False):
    dataset = gdal.GetDriverByName("GTiff").Create(
        str(path), WIDTH, HEIGHT, 1, gdal.GDT_Float32, options=["BIGTIFF=NO", *options])
    if georeferenced:
        crs = osr.SpatialReference()
        crs.ImportFromEPSG(EPSG)
        dataset.SetSpatialRef(crs)
        dataset.SetGeoTransform((ORIGIN[0], STEP[0], 0.125 if rotated else 0, ORIGIN[1], 0, STEP[1]))
    if point:
        dataset.SetMetadataItem("AREA_OR_POINT", "Point")
    band = dataset.GetRasterBand(1)
    if nodata is not None:
        band.SetNoDataValue(nodata)
    values = [(row * 64 + col - 900) * 0.25 for row in range(HEIGHT) for col in range(WIDTH)]
    values[0] = -9999.0
    values[15 * WIDTH + 15] = math.nan
    values[18 * WIDTH + 16] = -0.0
    band.WriteRaster(0, 0, WIDTH, HEIGHT, struct.pack(f"={len(values)}f", *values))
    band = dataset = None


def replace_tiff_value(path, tag_id, field_type, fmt, *values):
    # Patch only the GDAL-generated TIFF field. GDAL reads the resulting reference again.
    data = bytearray(path.read_bytes())
    order = {b"II": "<", b"MM": ">"}[bytes(data[:2])]
    ifd, = struct.unpack_from(order + "I", data, 4)
    count, = struct.unpack_from(order + "H", data, ifd)
    for pos in range(ifd + 2, ifd + 2 + 12 * count, 12):
        tag, typ, length = struct.unpack_from(order + "HHI", data, pos)
        if tag == tag_id:
            assert typ == field_type and length == len(values)
            value_pos = pos + 8
            if struct.calcsize(order + fmt) > 4:
                value_pos, = struct.unpack_from(order + "I", data, value_pos)
            struct.pack_into(order + fmt, data, value_pos, *values)
            path.write_bytes(data)
            return
    raise AssertionError(f"GDAL fixture has no tag {tag_id}")


def create_performance_fixture(path):
    width, height = 3072, 2048
    dataset = gdal.GetDriverByName("GTiff").Create(
        str(path), width, height, 1, gdal.GDT_Float32,
        options=["BIGTIFF=NO", "TILED=YES", "BLOCKXSIZE=256", "BLOCKYSIZE=256",
                 "COMPRESS=DEFLATE", "PREDICTOR=1", "NUM_THREADS=1"])
    band = dataset.GetRasterBand(1)
    for row in range(height):
        values = [((col * col + row * 13 + col * row) % 4093 - 2046) / 8 for col in range(width)]
        band.WriteRaster(0, row, width, 1, struct.pack(f"={width}f", *values))
    band = dataset = None
    print(f"{path} {width}x{height} tile=256x256 Float32 DEFLATE predictor=1 {path.stat().st_size} bytes")


def run(cli, *args):
    return subprocess.check_output([cli, *map(str, args)], text=True)


def properties(text):
    return dict(line.split("=", 1) for line in text.splitlines())


def floats(text):
    return tuple(map(float, text.split(",")))


def decode_samples(band, window):
    count = window[2] * window[3]
    raw = band.ReadRaster(*window, buf_type=gdal.GDT_Float32)
    return struct.unpack(f"={count}I", raw), struct.unpack(f"={count}f", raw)


def verify(cli_paths, java21, jar, fixture, compression):
    dataset = gdal.Open(str(fixture))
    band = dataset.GetRasterBand(1)
    assert band.DataType == gdal.GDT_Float32
    assert dataset.RasterCount == 1
    transform = dataset.GetGeoTransform(can_return_null=True)
    crs = dataset.GetSpatialRef()
    epsg = crs.GetAuthorityCode(None) if crs else "absent"
    nodata = band.GetNoDataValue()
    marker = fixture.read_bytes()[:2]
    expected_info = {
        "size": f"{dataset.RasterXSize},{dataset.RasterYSize}",
        "bands": str(dataset.RasterCount),
        "sampleType": gdal.GetDataTypeName(band.DataType),
        "byteOrder": "BIG_ENDIAN" if marker == b"MM" else "LITTLE_ENDIAN",
        "compression": str(compression),
        "predictor": "1",
        "layout": "tiles" if band.GetBlockSize()[0] != dataset.RasterXSize else "strips",
        "block": ",".join(map(str, band.GetBlockSize())),
        "epsg": epsg,
        "georeferenced": str(transform is not None).lower(),
    }
    for cli in cli_paths:
        info = properties(run(cli, "info", fixture))
        for key, value in expected_info.items():
            assert info[key] == value, (cli, fixture.name, key, info[key], value)
        if nodata is None:
            assert info["noData"] == "absent"
        elif math.isnan(nodata):
            assert math.isnan(float(info["noData"]))
        else:
            assert float(info["noData"]) == nodata
        if transform is not None:
            west, dx, shear_x, north, shear_y, dy = transform
            assert shear_x == shear_y == 0
            assert info["rasterType"] == dataset.GetMetadataItem("AREA_OR_POINT").replace("Area", "PixelIsArea")
            assert floats(info["origin"]) == (west, north)
            assert floats(info["step"]) == (dx, dy)
            assert floats(info["extent"]) == (west, north + HEIGHT * dy, west + WIDTH * dx, north)
        for col, row in [(0, 0), (15, 15), (16, 18), (34, 36)]:
            sample = float(run(cli, "sample", fixture, "--col", col, "--row", row))
            expected, _ = decode_samples(band, (col, row, 1, 1))
            assert struct.unpack(">I", struct.pack(">f", sample)) == expected, (cli, col, row, sample, expected)

    print(f"{fixture.name}: {expected_info}, transform={transform}, NoData={nodata}; CLI samples match")
    for window in (FULL, CROSSING):
        bits, samples = decode_samples(band, window)
        raw = subprocess.check_output([java21, "-cp", jar, JAVA_SOURCE, fixture, *map(str, window)])
        assert raw == struct.pack(f">{len(bits)}I", *bits), (fixture.name, window)
        non_nan = [sample for sample in samples if not math.isnan(sample)]
        mean = math.fsum(non_nan) / len(non_nan)
        for cli in cli_paths:
            stats = properties(run(cli, "stats", fixture, "--window", ",".join(map(str, window))))
            assert int(stats["samples"]) == len(samples)
            assert int(stats["nan"]) == len(samples) - len(non_nan)
            assert (float(stats["min"]), float(stats["max"]), float(stats["mean"])) == (
                min(non_nan), max(non_nan), mean), (cli, window, stats)

        print(f"  {window}: {len(bits)} exact Float32 values; "
              f"min={min(non_nan)}, max={max(non_nan)}, mean={mean}, NaN={len(samples) - len(non_nan)}")


def reject(cli, expected, *args, env=None):
    completed = subprocess.run([cli, *map(str, args)], text=True, capture_output=True, check=False, env=env)
    assert completed.returncode == 1 and not completed.stdout and expected in completed.stderr, (
        cli, args, completed.returncode, completed.stdout, completed.stderr)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--cli", action="append", type=Path)
    parser.add_argument("--java21", type=Path)
    parser.add_argument("--jar", type=Path)
    parser.add_argument("--performance-fixture", type=Path)
    args = parser.parse_args()
    gdal.UseExceptions()
    osr.UseExceptions()
    if args.performance_fixture:
        create_performance_fixture(args.performance_fixture)
        return
    if not args.cli or not args.java21 or not args.jar:
        parser.error("provide --cli, --java21 and --jar")
    cli_paths = [cli.resolve() for cli in args.cli]
    print(gdal.VersionInfo("--version"))
    with tempfile.TemporaryDirectory() as temp:
        root = Path(temp)
        strips = root / "little-none-strips.tif"
        tiles = root / "big-deflate-tiles.tif"
        legacy = root / "little-old-deflate-strips.tif"
        point = root / "pixel-is-point.tif"
        rotation = root / "rotation.tif"
        malformed = root / "malformed.tif"
        sparse = root / "empty-strip.tif"
        create(strips, ["ENDIANNESS=LITTLE", "BLOCKYSIZE=8", "COMPRESS=NONE"], nodata=-9999.0)
        create(tiles, ["ENDIANNESS=BIG", "TILED=YES", "BLOCKXSIZE=16", "BLOCKYSIZE=32",
                       "COMPRESS=DEFLATE", "PREDICTOR=1"], nodata=math.nan)
        create(legacy, ["ENDIANNESS=LITTLE", "BLOCKYSIZE=8", "COMPRESS=DEFLATE", "PREDICTOR=1"],
               georeferenced=False)
        # Both compression IDs describe the same zlib stream.
        replace_tiff_value(tiles, 259, 3, "H", 8)
        replace_tiff_value(legacy, 259, 3, "H", 32946)
        # Keep the same model transform but anchor the scale away from pixel (0, 0).
        replace_tiff_value(strips, 33922, 12, "6d", 3, 5, 0,
                           ORIGIN[0] + 3 * STEP[0], ORIGIN[1] + 5 * STEP[1], 0)
        create(point, [], point=True)
        create(rotation, [], rotated=True)
        malformed.write_bytes(b"II\x2a\x00")
        dataset = gdal.GetDriverByName("GTiff").Create(
            str(sparse), 8192, 8192, 1, gdal.GDT_Float32,
            options=["BIGTIFF=NO", "BLOCKYSIZE=8192", "SPARSE_OK=YES"])
        dataset = None
        for fixture, compression in ((strips, 1), (tiles, 8), (legacy, 32946)):
            verify(cli_paths, args.java21, args.jar, fixture, compression)
        for cli in cli_paths:
            reject(cli, "PixelIsPoint", "info", point)
            reject(cli, "34264", "info", rotation)
            reject(cli, "Truncated TIFF", "info", malformed)
            reject(cli, "Window", "sample", strips, "--col", WIDTH, "--row", "0")
            reject(cli, "Usage:", "stats", strips, "--window", "0,1,2")
            reject(cli, "Invalid TIFF range", "stats", sparse, "--window", "0,0,8192,8192",
                   env={**os.environ, "JAVA_OPTS": "-Xmx16m"})
        print(f"{len(cli_paths)} CLI(s): six negative exit-code and error checks each")


if __name__ == "__main__":
    main()
