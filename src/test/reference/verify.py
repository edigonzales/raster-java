#!/usr/bin/env python3
"""Compare the actual CLI and Java 21 library JAR with small GDAL-generated GeoTIFFs."""

import argparse
import math
import os
import random
import shutil
import ssl
import struct
import subprocess
import sys
import tempfile
from contextlib import contextmanager
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from threading import Thread

from osgeo import gdal, osr
from osgeo_utils.samples.validate_cloud_optimized_geotiff import validate as validate_cog

WIDTH, HEIGHT = 35, 37
ORIGIN = (2600000.25, 1200000.75)
STEP = (2.5, -1.25)
EPSG = 2056
FULL = (0, 0, WIDTH, HEIGHT)
CROSSING = (14, 15, 6, 19)
JAVA_SOURCE = Path(__file__).with_name("ReadRaster.java")
SOLOTHURN_COG = ("https://files.geo.so.ch/ch.swisstopo.swissalti3d_2025.dtm/"
                 "aktuell/ch.swisstopo.swissalti3d_2025.dtm.tif")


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


def create_performance_fixture(path, codec="DEFLATE", bigtiff=False):
    width, height = 3072, 2048
    dataset = gdal.GetDriverByName("GTiff").Create(
        str(path), width, height, 1, gdal.GDT_Float32,
        options=[f"BIGTIFF={'YES' if bigtiff else 'NO'}", "TILED=YES", "BLOCKXSIZE=256", "BLOCKYSIZE=256",
                 f"COMPRESS={codec}", "PREDICTOR=1", "NUM_THREADS=1"])
    band = dataset.GetRasterBand(1)
    for row in range(height):
        values = [((col * col + row * 13 + col * row) % 4093 - 2046) / 8 for col in range(width)]
        band.WriteRaster(0, row, width, 1, struct.pack(f"={width}f", *values))
    band = dataset = None
    print(f"{path} {width}x{height} tile=256x256 Float32 {codec} predictor=1 {path.stat().st_size} bytes")


def run(cli, *args):
    return subprocess.check_output([cli, *map(str, args)], text=True, stderr=subprocess.PIPE)


def properties(text):
    return dict(line.split("=", 1) for line in text.splitlines())


def floats(text):
    return tuple(map(float, text.split(",")))


def decode_samples(band, window):
    count = window[2] * window[3]
    raw = band.ReadRaster(*window, buf_type=gdal.GDT_Float32)
    return struct.unpack(f"={count}I", raw), struct.unpack(f"={count}f", raw)


def verify(cli_paths, java21, classpath, fixture, compression):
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
            assert info["rasterType"] == "PixelIs" + dataset.GetMetadataItem("AREA_OR_POINT")
            assert floats(info["origin"]) == (west, north)
            assert floats(info["step"]) == (dx, dy)
            assert floats(info["extent"]) == (west, north + HEIGHT * dy, west + WIDTH * dx, north)
            assert floats(info["firstCenter"]) == (west + dx / 2, north + dy / 2)
            assert floats(info["lastCenter"]) == (west + (WIDTH - .5) * dx, north + (HEIGHT - .5) * dy)
        for col, row in [(0, 0), (15, 15), (16, 18), (34, 36)]:
            sample = float(run(cli, "sample", fixture, "--col", col, "--row", row))
            expected, _ = decode_samples(band, (col, row, 1, 1))
            assert struct.unpack(">I", struct.pack(">f", sample)) == expected, (cli, col, row, sample, expected)

    print(f"{fixture.name}: {expected_info}, transform={transform}, NoData={nodata}; CLI samples match")
    for window in (FULL, CROSSING):
        bits, samples = decode_samples(band, window)
        raw = subprocess.check_output([java21, "-cp", classpath, JAVA_SOURCE, fixture, *map(str, window)])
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


def verify_variants(root, cli_paths, java21, classpath):
    # Cover the changed TIFF dimensions without multiplying unrelated variants.
    cases = (
        ("UInt8", "B", gdal.GDT_Byte, 3, "LZW", 2, True, False, "LITTLE", False, "RGB", None),
        ("UInt8", "B", gdal.GDT_Byte, 4, "DEFLATE", 2, False, True, "BIG", True, "RGB", "PREMULTIPLIED"),
        ("UInt8", "B", gdal.GDT_Byte, 4, "ZSTD", 1, True, False, "BIG", False, "RGB", "NON-PREMULTIPLIED"),
        ("Int8", "b", gdal.GDT_Int8, 1, "NONE", 1, False, False, "BIG", False, "MINISBLACK", None),
        ("UInt16", "H", gdal.GDT_UInt16, 2, "ZSTD", 2, True, True, "LITTLE", True, "MINISBLACK", None),
        ("Int16", "h", gdal.GDT_Int16, 1, "LZW", 1, False, False, "BIG", True, "MINISBLACK", None),
        ("UInt32", "I", gdal.GDT_UInt32, 3, "LZW", 2, True, False, "BIG", True, "MINISBLACK", None),
        ("Int32", "i", gdal.GDT_Int32, 2, "DEFLATE", 2, False, True, "LITTLE", False, "MINISBLACK", None),
        ("Float32", "f", gdal.GDT_Float32, 3, "LZW", 3, True, False, "LITTLE", True, "MINISBLACK", None),
        # GDAL 3.8.4 can byte-swap Predictor 3 values when writing big-endian TIFFs.
        ("Float64", "d", gdal.GDT_Float64, 2, "DEFLATE", 3, True, False, "LITTLE", False, "MINISBLACK", None),
        ("Float64", "d", gdal.GDT_Float64, 2, "ZSTD", 3, False, True, "LITTLE", True, "MINISBLACK", None),
    )
    codecs = {"NONE": 1, "LZW": 5, "DEFLATE": 8, "ZSTD": 50000}
    alpha_names = {None: "NONE", "PREMULTIPLIED": "ASSOCIATED", "NON-PREMULTIPLIED": "UNASSOCIATED"}
    for number, (name, fmt, dtype, bands, codec, pred, tiled, planar, endian, bigtiff, photo, alpha) in enumerate(cases):
        path = root / f"{number}-{name}-{codec}.tif"
        options = [f"BIGTIFF={'YES' if bigtiff else 'NO'}", f"ENDIANNESS={endian}", f"COMPRESS={codec}",
                   f"PREDICTOR={pred}", f"INTERLEAVE={'BAND' if planar else 'PIXEL'}", f"PHOTOMETRIC={photo}"]
        if tiled:
            options += ["TILED=YES", "BLOCKXSIZE=16", "BLOCKYSIZE=32"]
        else:
            options += ["BLOCKYSIZE=8"]
        if alpha:
            options.append("ALPHA=" + alpha)
        dataset = gdal.GetDriverByName("GTiff").Create(str(path), WIDTH, HEIGHT, bands, dtype, options=options)
        randomizer = random.Random(20261128)
        size = struct.calcsize("=" + fmt)
        count = WIDTH * HEIGHT
        for band in range(bands):
            if fmt in "fd":
                divisor = 16 if fmt == "f" else 2**18
                offset = 0 if fmt == "f" else 2**30
                values = [offset + randomizer.randrange(-4096, 4096) / divisor for _ in range(count)]
                values[0], values[15 * WIDTH + 15], values[18 * WIDTH + 16] = -0.0, math.nan, 0.0
                if fmt == "d":
                    values[WIDTH - 2] = values[WIDTH - 1] = sys.float_info.max
                    values[WIDTH:WIDTH + 3] = [sys.float_info.max, sys.float_info.max, -math.inf]
            else:
                bits = 8 * size
                lower = -(1 << (bits - 1)) if fmt.islower() else 0
                upper = lower + (1 << bits) - 1
                values = [randomizer.randint(lower, upper) for _ in range(count)]
                values[0], values[15 * WIDTH + 15], values[18 * WIDTH + 16] = lower, upper, lower + 1
            dataset.GetRasterBand(band + 1).WriteRaster(0, 0, WIDTH, HEIGHT, struct.pack(f"={count}{fmt}", *values))
        dataset = None
        dataset = gdal.Open(str(path))
        assert dataset.RasterCount == bands
        assert all(dataset.GetRasterBand(band + 1).DataType == dtype for band in range(bands))
        if alpha:
            assert dataset.GetRasterBand(4).GetColorInterpretation() == gdal.GCI_AlphaBand
        for window in (FULL, CROSSING):
            samples = bands * window[2] * window[3]
            data = dataset.ReadRaster(*window, buf_type=dtype, buf_pixel_space=bands * size,
                                      buf_line_space=window[2] * bands * size, buf_band_space=size)
            bits = {1: "B", 2: "H", 4: "I", 8: "Q"}[size]
            expected = struct.pack(f">{samples}{bits}", *struct.unpack(f"={samples}{bits}", data))
            actual = subprocess.check_output([java21, "-cp", classpath, JAVA_SOURCE, path, *map(str, window)])
            assert actual == expected, (path.name, window)
        for cli in cli_paths:
            info = properties(run(cli, "info", path))
            expected = {"sampleType": name, "bands": str(bands), "container": "BigTIFF" if bigtiff else "Classic TIFF",
                        "compression": str(codecs[codec]), "predictor": str(pred), "byteOrder": endian + "_ENDIAN",
                        "planarConfiguration": "2" if planar else "1", "alpha": alpha_names[alpha],
                        "photometricInterpretation": "2" if photo == "RGB" else "1",
                        "layout": "tiles" if tiled else "strips"}
            assert all(info[key] == value for key, value in expected.items()), (path.name, info, expected)
            for band in range(bands):
                for col, row in ((0, 0), (15, 15), (16, 18), (34, 36)):
                    sample = run(cli, "sample", path, "--col", col, "--row", row, "--band", band)
                    ref = dataset.GetRasterBand(band + 1).ReadRaster(col, row, 1, 1)
                    expected = struct.unpack("=" + fmt, ref)[0]
                    parsed = float(sample) if fmt in "fd" else int(sample)
                    if fmt in "fd" and math.isnan(expected):
                        assert math.isnan(parsed), (path.name, band, col, row, sample)
                    else:
                        assert struct.pack("=" + fmt, parsed) == ref, (path.name, band, col, row, sample, expected)
            reject(cli, "Band index", "sample", path, "--col", 0, "--row", 0, "--band", bands)
            if fmt == "d":
                stats = properties(run(cli, "stats", path, "--window", f"{WIDTH - 2},0,2,1"))
                assert float(stats["mean"]) == sys.float_info.max, stats
                stats = properties(run(cli, "stats", path, "--window", "0,1,3,1"))
                assert float(stats["mean"]) == -math.inf, stats
        print(f"{path.name}: {bands} band(s), {endian}, predictor {pred}; exact GDAL windows and CLI samples")
        if codec == "ZSTD" and photo == "RGB":
            offset = int(dataset.GetRasterBand(1).GetMetadataItem("BLOCK_OFFSET_0_0", "TIFF"))
            dataset = None
            damaged = path.with_name("broken-zstd.tif")
            shutil.copyfile(path, damaged)
            with damaged.open("r+b") as file:
                file.seek(offset)
                file.write(b"\0")
            for cli in cli_paths:
                reject(cli, "Invalid ZSTD TIFF block", "sample", damaged, "--col", 0, "--row", 0)


def verify_sparse_bigtiff(root, cli_paths, java21, classpath):
    path = root / "offset-above-4GiB.tif"
    dataset = gdal.GetDriverByName("GTiff").Create(
        str(path), 2, 1, 1, gdal.GDT_UInt32, options=["BIGTIFF=YES", "ENDIANNESS=LITTLE"])
    dataset.GetRasterBand(1).WriteRaster(0, 0, 2, 1, struct.pack("=2I", 0xF1234567, 0xFFFFFFFF))
    dataset = None
    data = path.read_bytes()
    ifd, = struct.unpack_from("<Q", data, 8)
    count, = struct.unpack_from("<Q", data, ifd)
    offset = 2**32 + 16
    for entry in range(ifd + 8, ifd + 8 + 20 * count, 20):
        tag, kind, length = struct.unpack_from("<HHQ", data, entry)
        if tag == 273:
            assert (kind, length) == (16, 1)
            old, = struct.unpack_from("<Q", data, entry + 12)
            with path.open("r+b") as file:
                file.seek(entry + 12)
                file.write(struct.pack("<Q", offset))
                file.seek(offset)
                file.write(data[old:old + 8])
            break
    else:
        raise AssertionError("Missing BigTIFF strip offset")
    assert path.stat().st_size == offset + 8
    dataset = gdal.Open(str(path))
    raw = dataset.GetRasterBand(1).ReadRaster(0, 0, 2, 1)
    expected = struct.unpack("=2I", raw)
    assert expected == (0xF1234567, 0xFFFFFFFF)
    actual = subprocess.check_output([java21, "-Xmx32m", "-cp", classpath, JAVA_SOURCE, path, "0", "0", "2", "1"])
    assert actual == struct.pack(">2I", *expected)
    for cli in cli_paths:
        assert int(run(cli, "sample", path, "--col", 1, "--row", 0)) == expected[1]
    print(f"{path.name}: sparse strip read at {offset} bytes")


def verify_short_tile_offset(root, cli_paths, java21, classpath):
    path = root / "short-bigtiff-tile-offset.tif"
    dataset = gdal.GetDriverByName("GTiff").Create(
        str(path), 16, 16, 1, gdal.GDT_Byte,
        options=["BIGTIFF=YES", "ENDIANNESS=LITTLE", "TILED=YES", "BLOCKXSIZE=16", "BLOCKYSIZE=16"])
    dataset.GetRasterBand(1).WriteRaster(0, 0, 16, 16, bytes(range(256)))
    dataset = None
    data = bytearray(path.read_bytes())
    ifd, = struct.unpack_from("<Q", data, 8)
    count, = struct.unpack_from("<Q", data, ifd)
    for entry in range(ifd + 8, ifd + 8 + 20 * count, 20):
        tag, kind, length = struct.unpack_from("<HHQ", data, entry)
        if tag == 324:
            assert (kind, length) == (16, 1)
            offset, = struct.unpack_from("<Q", data, entry + 12)
            assert offset < 2**16
            struct.pack_into("<H", data, entry + 2, 3)
            break
    else:
        raise AssertionError("Missing BigTIFF tile offset")
    path.write_bytes(data)
    dataset = gdal.Open(str(path))
    expected = dataset.GetRasterBand(1).ReadRaster(0, 0, 16, 16)
    assert expected == bytes(range(256))
    assert subprocess.check_output([java21, "-cp", classpath, JAVA_SOURCE, path, "0", "0", "16", "16"]) == expected
    for cli in cli_paths:
        assert int(run(cli, "sample", path, "--col", 15, "--row", 15)) == 255
    print(f"{path.name}: exact GDAL window and CLI samples with SHORT TileOffsets")


def crs(epsg):
    reference = osr.SpatialReference()
    reference.ImportFromEPSG(epsg)
    return reference


def create_metadata_fixture(path):
    dataset = gdal.GetDriverByName("GTiff").Create(
        str(path), 16, 16, 2, gdal.GDT_Float32, options=["PHOTOMETRIC=MINISBLACK", "GEOTIFF_VERSION=1.1"])
    compound = osr.SpatialReference()
    compound.SetCompoundCS("LV95 and LN02", crs(2056), crs(5728))
    dataset.SetSpatialRef(compound)
    dataset.SetGeoTransform((ORIGIN[0], STEP[0], 0, ORIGIN[1], 0, STEP[1]))
    for index, name, scale, offset, raw in ((1, "Höhe & Qualität", 0.5, -5., 42.), (2, "Variance", 2.5, 1., 17.)):
        band = dataset.GetRasterBand(index)
        band.SetDescription(name)
        band.SetScale(scale)
        band.SetOffset(offset)
        band.SetNoDataValue(0.1)
        band.Fill(raw)
        band.WriteRaster(0, 0, 1, 1, struct.pack("=f", 0.1))
    band = dataset = None


def verify_metadata_and_crs(root, cli_paths, java21, classpath):
    path = root / "band-crs.tif"
    create_metadata_fixture(path)
    dataset = gdal.Open(str(path))
    values = [dataset.GetRasterBand(index).ReadRaster(0, 0, 2, 1) for index in (1, 2)]
    bits = [struct.unpack("=2I", raw) for raw in values]
    expected = struct.pack(">4I", bits[0][0], bits[1][0], bits[0][1], bits[1][1])
    assert subprocess.check_output([java21, "-cp", classpath, JAVA_SOURCE, path, "0", "0", "2", "1"]) == expected

    reference = dataset.GetSpatialRef()
    cases = {}
    for format in ("WKT1_GDAL", "WKT2_2019"):
        wkt = root / (format + ".wkt")
        wkt.write_text(reference.ExportToWkt(["FORMAT=" + format]), encoding="utf-8")
        cases[wkt] = ("MATCH", "MATCH")
    bad_shift = root / "wrong-easting.wkt"
    bad_shift.write_text(next(iter(cases)).read_text().replace("2600000", "2600001", 1),
                         encoding="utf-8")
    cases[bad_shift] = ("UNKNOWN", "MATCH")
    wrong_units = root / "wrong-linear-unit.wkt"
    original = crs(2056).ExportToWkt(["FORMAT=WKT1_GDAL"])
    wrong_units.write_text(original.replace('UNIT["metre",1,', 'UNIT["metre",0.3048,'), encoding="utf-8")
    cases[wrong_units] = ("UNKNOWN", "UNKNOWN")
    compound = osr.SpatialReference()
    compound.SetCompoundCS("LV95 and LHN95", crs(2056), crs(5729))
    wrong_vertical = root / "other-height.wkt"
    wrong_vertical.write_text(compound.ExportToWkt(["FORMAT=WKT2_2019"]), encoding="utf-8")
    cases[wrong_vertical] = ("MATCH", "DIFFERENT")
    pdal_shift = root / "pdal-with-datum-shift.wkt"
    datum = 'AUTHORITY["EPSG","6150"]'
    shifted = original.replace(datum, "TOWGS84[674.374,15.056,405.346,0,0,0,0]," + datum)
    assert shifted != original
    pdal_shift.write_text(shifted, encoding="utf-8")
    cases[pdal_shift] = ("MATCH", "UNKNOWN")
    for index, (stored, canonical, direction) in enumerate((
            ("46.9524055555556", 46.952405555555565, 1),
            ("7.43958333333333", 7.439583333333333, -1))):
        assert stored in original
        for ulps in (8, 9):
            angle = canonical + direction * ulps * math.ulp(canonical)
            boundary = root / f"lv95-angle-{index}-{ulps}.wkt"
            boundary.write_text(original.replace(stored, str(angle)), encoding="utf-8")
            cases[boundary] = ("MATCH" if ulps == 8 else "UNKNOWN", "UNKNOWN")
    for file, expected in cases.items():
        result = subprocess.check_output(
            [java21, "-cp", classpath, JAVA_SOURCE, "--crs", path, file], text=True).strip()
        assert tuple(result.split(",")) == expected, (file.name, result)

    external = root / "external-crs.tsv"
    wkt = crs(32632).ExportToWkt(["FORMAT=WKT2_2019"])
    external.write_text("32632\tPROJECTED\tmetre\teast,north\tWGS 84 / UTM zone 32N\t" + wkt + "\n", encoding="utf-8")
    geocentric = root / "geocentric-catalog.tsv"
    wkt = crs(4978).ExportToWkt(["FORMAT=WKT2_2019"])
    assert "CS[Cartesian,3]" in wkt
    geocentric.write_text("4978\tGEOGRAPHIC\tmetre\teast,north\tWGS 84\t" + wkt + "\n", encoding="utf-8")

    masked = root / "masked.tif"
    prior = gdal.GetConfigOption("GDAL_TIFF_INTERNAL_MASK")
    gdal.SetConfigOption("GDAL_TIFF_INTERNAL_MASK", "YES")
    try:
        with_mask = gdal.GetDriverByName("GTiff").Create(str(masked), 16, 16, 1, gdal.GDT_Byte)
        with_mask.GetRasterBand(1).Fill(1)
        with_mask.CreateMaskBand(gdal.GMF_PER_DATASET)
        with_mask.GetRasterBand(1).GetMaskBand().Fill(255)
        with_mask = None
    finally:
        gdal.SetConfigOption("GDAL_TIFF_INTERNAL_MASK", prior)

    for cli in cli_paths:
        info = properties(run(cli, "info", path))
        assert info["epsg"] == "2056" and info["verticalEpsg"] == "5728", info
        for index in range(2):
            band = dataset.GetRasterBand(index + 1)
            assert info[f"band.{index}.description"] == band.GetDescription(), info
            assert float(info[f"band.{index}.scale"]) == band.GetScale(), info
            assert float(info[f"band.{index}.offset"]) == band.GetOffset(), info
            nodata = struct.unpack("=f", struct.pack("=f", band.GetNoDataValue()))[0]
            assert float(info["noData"]) == nodata, info
        assert run(cli, "sample", path, "--col", 1, "--row", 0, "--band", 1).strip() == "17.0"
        definition = properties(run(cli, "crs", "EPSG:2056"))
        assert (definition["kind"], definition["unit"], definition["axes"]) == ("PROJECTED", "metre", "east,north")
        assert properties(run(cli, "crs", 32632))["epsg"] == "unknown"
        definition = properties(run(cli, "crs", 32632, "--catalog", external))
        assert definition["epsg"] == "32632" and definition["axes"] == "east,north"
        reject(cli, "Invalid CRS catalogue", "crs", 4978, "--catalog", geocentric)
        for file, expected in cases.items():
            comparison = properties(run(cli, "compare-crs", path, "--wkt", file))
            assert (comparison["horizontal"], comparison["vertical"]) == expected, (file.name, comparison)
        assert properties(run(cli, "info", masked))["hasMask"] == "true"
    print(f"{path.name}: GDAL band metadata, typed NoData, raw values, CRS comparisons and internal mask")


def create_cog(path, width, height, codec, bigtiff=False, point=False):
    source = gdal.GetDriverByName("MEM").Create("", width, height, 1, gdal.GDT_Float32)
    source.SetSpatialRef(crs(2056))
    source.SetGeoTransform((ORIGIN[0], STEP[0], 0, ORIGIN[1], 0, STEP[1]))
    source.SetMetadataItem("AREA_OR_POINT", "Point" if point else "Area")
    band = source.GetRasterBand(1)
    band.SetNoDataValue(-9999)
    for row in range(height):
        values = [((col * col + row * 13 + col * row) % 4093 - 2046) / 8 for col in range(width)]
        band.WriteRaster(0, row, width, 1, struct.pack(f"={width}f", *values))
    source.BuildOverviews("NEAREST", [2, 4])
    options = ["TILED=YES", "BLOCKXSIZE=128", "BLOCKYSIZE=128", "COPY_SRC_OVERVIEWS=YES",
               f"COMPRESS={codec}", f"BIGTIFF={'YES' if bigtiff else 'NO'}",
               f"ENDIANNESS={'BIG' if bigtiff else 'LITTLE'}"]
    gdal.GetDriverByName("GTiff").CreateCopy(str(path), source, options=options).Close()
    with path.open("rb") as file:
        assert file.read(4) == (b"MM\0+" if bigtiff else b"II*\0")


@contextmanager
def serve_ranges(root, tls=None):
    ranges = []

    class Handler(BaseHTTPRequestHandler):
        protocol_version = "HTTP/1.1"

        def log_message(self, *_):
            pass

        def do_GET(self):
            path = root / self.path.removeprefix("/")
            with path.open("rb") as file:
                size = path.stat().st_size
                first, last = map(int, self.headers["Range"].removeprefix("bytes=").split("-"))
                last = min(last, size - 1)
                ranges.append((first, last - first + 1))
                file.seek(first)
                self.send_response(206)
                self.send_header("Content-Range", f"bytes {first}-{last}/{size}")
                self.send_header("Content-Length", str(last - first + 1))
                self.send_header("ETag", '"reference"')
                self.end_headers()
                self.wfile.write(file.read(last - first + 1))

    with ThreadingHTTPServer(("127.0.0.1", 0), Handler) as server:
        if tls:
            context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
            context.load_cert_chain(*tls)
            server.socket = context.wrap_socket(server.socket, server_side=True)
        thread = Thread(target=server.serve_forever, daemon=True)
        thread.start()
        try:
            yield server.server_port, ranges
        finally:
            server.shutdown()
            thread.join()


def verify_cog(root, cli_paths, java21, classpath):
    cases = (("cog-classic.tif", "LZW", False, False), ("cog-big.tif", "ZSTD", True, True))
    with serve_ranges(root) as (port, ranges):
        for name, codec, bigtiff, point in cases:
            path = root / name
            create_cog(path, 257, 199, codec, bigtiff, point)
            url = f"http://127.0.0.1:{port}/{name}"
            dataset = gdal.Open(str(path))
            assert dataset.GetMetadataItem("LAYOUT", "IMAGE_STRUCTURE") == "COG"
            for index in (-1, 0, 1):
                reference = dataset if index < 0 else gdal.OpenEx(
                    str(path), open_options=[f"OVERVIEW_LEVEL={index}"])
                width, height = reference.RasterXSize, reference.RasterYSize
                west, dx, _, north, _, dy = reference.GetGeoTransform()
                choice = [] if index < 0 else ["--overview", index]
                sample = (width - 1, height - 1, 1, 1)
                _, value = decode_samples(reference.GetRasterBand(1), sample)
                window = (min(width - 9, 124), min(height - 7, 124), 9, 7)
                bits, values = decode_samples(reference.GetRasterBand(1), window)
                for cli in cli_paths:
                    info = properties(run(cli, "info", url, *choice))
                    assert info == properties(run(cli, "info", path, *choice))
                    assert info["size"] == f"{width},{height}" and info["epsg"] == "2056"
                    assert info["rasterType"] == ("PixelIsPoint" if point else "PixelIsArea")
                    assert floats(info["origin"]) == (west, north)
                    assert all(math.isclose(got, want, rel_tol=1e-14)
                               for got, want in zip(floats(info["step"]), (dx, dy), strict=True))
                    assert info["noData"] == "-9999.0"
                    if index < 0:
                        assert (info["overviewCount"], info["overview.0"], info["overview.1"]) == (
                            "2", "129,100", "65,50")
                    assert float(run(cli, "sample", url, "--col", sample[0], "--row", sample[1], *choice)) == value[0]
                    stats = properties(run(cli, "stats", url, "--window", ",".join(map(str, window)), *choice))
                    assert (float(stats["min"]), float(stats["max"]), float(stats["mean"])) == (
                        min(values), max(values), math.fsum(values) / len(values))
                raw = subprocess.check_output([java21, "-cp", classpath, JAVA_SOURCE, url, *map(str, window),
                                               *([] if index < 0 else [str(index)])])
                assert raw == struct.pack(f">{len(bits)}I", *bits), (name, index)
            for cli in cli_paths:
                reject(cli, "Overview index", "info", url, "--overview", 2)
            print(f"{name}: {codec}, Area/Point={dataset.GetMetadataItem('AREA_OR_POINT')}, "
                  "full resolution and two odd-sized overviews agree with GDAL locally and over HTTP")
        large = root / "cog-range-performance.tif"
        create_cog(large, 3072, 2048, "DEFLATE")
        url = f"http://127.0.0.1:{port}/{large.name}"
        for cli in cli_paths:
            ranges.clear()
            run(cli, "stats", url, "--window", "250,250,32,32")
            transferred = sum(size for _, size in ranges)
            assert 0 < transferred < large.stat().st_size // 8, (cli, len(ranges), transferred)
            print(f"{cli.name}: 32x32 range window, {len(ranges)} requests, "
                  f"{transferred} of {large.stat().st_size} bytes")


def verify_https(root, cli_paths, java21, classpath):
    cert, key = root / "local.pem", root / "local.key"
    trust = root / "trust.p12"
    config = root / "openssl.cnf"
    config.write_text("[req]\nprompt=no\ndistinguished_name=dn\nx509_extensions=ext\n"
                      "[dn]\nCN=localhost\n[ext]\nsubjectAltName=DNS:localhost\n")
    subprocess.run(["openssl", "req", "-x509", "-newkey", "rsa:2048", "-nodes", "-days", "2",
                    "-config", config, "-keyout", key, "-out", cert], check=True, capture_output=True)
    subprocess.run([java21.with_name("keytool"), "-importcert", "-noprompt", "-alias", "local", "-file", cert,
                    "-keystore", trust, "-storetype", "PKCS12", "-storepass", "changeit"],
                   check=True, capture_output=True)
    jvm = [f"-Djavax.net.ssl.trustStore={trust}", "-Djavax.net.ssl.trustStorePassword=changeit"]
    with serve_ranges(root, (cert, key)) as (port, _):
        url = f"https://localhost:{port}/cog-classic.tif"
        insecure = url.replace("localhost", "127.0.0.1")
        file = root / "cog-classic.tif"
        for cli in cli_paths:
            actual = [cli]
            env = os.environ.copy()
            with cli.open("rb") as stream:
                if stream.read(2) == b"#!":
                    env["JAVA_OPTS"] = " ".join(jvm)
                else:
                    actual.extend(jvm)
            stats = ["--window", "127,127,3,4"]
            trusted = subprocess.check_output([*actual, "stats", url, *stats], text=True, env=env)
            assert trusted == run(cli, "stats", file, *stats)
            for command, options in (([*actual, "info", insecure], env), ([cli, "info", url], os.environ)):
                failed = subprocess.run(command, text=True, capture_output=True, env=options, check=False)
                assert failed.returncode == 1 and not failed.stdout and ("certif" in failed.stderr.lower()
                        or "pkix" in failed.stderr.lower()), (command, failed)
        window = (127, 127, 3, 4)
        dataset = gdal.Open(str(file))
        bits, _ = decode_samples(dataset.GetRasterBand(1), window)
        raw = subprocess.check_output([java21, *jvm, "-cp", classpath, JAVA_SOURCE, url, *map(str, window)])
        assert raw == struct.pack(f">{len(bits)}I", *bits)
        print("HTTPS: trusted certificate, wrong hostname and untrusted issuer checked using actual products")


def verify_public_cog(cli_paths, java21, classpath):
    gdal.SetConfigOption("GDAL_DISABLE_READDIR_ON_OPEN", "EMPTY_DIR")
    gdal.SetConfigOption("CPL_VSIL_CURL_ALLOWED_EXTENSIONS", ".tif")
    gdal.SetConfigOption("GDAL_HTTP_TIMEOUT", "15")
    dataset = gdal.Open("/vsicurl/" + SOLOTHURN_COG)
    band = dataset.GetRasterBand(1)
    window = (30800, 67000, 200, 200)  # LV95 2607400,1228400,2607500,1228500
    bits, samples = decode_samples(band, window)
    raw = subprocess.check_output([java21, "-cp", classpath, JAVA_SOURCE, SOLOTHURN_COG, *map(str, window)])
    assert raw == struct.pack(f">{len(bits)}I", *bits)
    west, dx, _, north, _, dy = dataset.GetGeoTransform()
    for cli in cli_paths:
        info = properties(run(cli, "info", SOLOTHURN_COG))
        assert info["size"] == f"{dataset.RasterXSize},{dataset.RasterYSize}"
        assert floats(info["origin"]) == (west, north) and floats(info["step"]) == (dx, dy)
        assert info["epsg"] == dataset.GetSpatialRef().GetAuthorityCode(None)
        assert int(info["overviewCount"]) == band.GetOverviewCount()
        assert float(info["noData"]) == band.GetNoDataValue()
        stats = properties(run(cli, "stats", SOLOTHURN_COG, "--window", ",".join(map(str, window))))
        assert int(stats["samples"]) == len(samples)
        # Float32 extrema are rendered as their shortest round-trip decimal strings.
        assert struct.pack(">ff", float(stats["min"]), float(stats["max"])) == struct.pack(
            ">ff", min(samples), max(samples))
        assert float(stats["mean"]) == math.fsum(samples) / len(samples)
        print(f"{cli}: Solothurn COG {info['size']}, {info['overviewCount']} overviews, "
              f"window {window}, statistics {stats}")


def compare_copy(source, output):
    reference = gdal.Open(str(source))
    result = gdal.Open(str(output))
    assert (result.RasterXSize, result.RasterYSize, result.RasterCount) == (
        reference.RasterXSize, reference.RasterYSize, reference.RasterCount)
    assert result.GetGeoTransform(can_return_null=True) == reference.GetGeoTransform(can_return_null=True)
    assert result.GetMetadataItem("AREA_OR_POINT") == reference.GetMetadataItem("AREA_OR_POINT")
    crs = reference.GetSpatialRef()
    if crs:
        assert result.GetSpatialRef().IsSame(crs)
    for index in range(1, reference.RasterCount + 1):
        expected, actual = reference.GetRasterBand(index), result.GetRasterBand(index)
        assert expected.DataType == actual.DataType
        assert expected.GetColorInterpretation() == actual.GetColorInterpretation()
        assert expected.GetDescription() == actual.GetDescription()
        assert expected.GetUnitType() == actual.GetUnitType()
        assert expected.GetScale() == actual.GetScale() and expected.GetOffset() == actual.GetOffset()
        no_data = expected.GetNoDataValue()
        if no_data is not None and math.isnan(no_data):
            assert math.isnan(actual.GetNoDataValue())
        else:
            assert no_data == actual.GetNoDataValue()
        assert expected.ReadRaster() == actual.ReadRaster(), (source, output, index)
    return result


def write_copy(output, source, producer, compression, predictor, container, tile, cog=False, average=False,
               zstd_level=None):
    if isinstance(producer, list):
        subprocess.run([*producer, "--write", source, output, container, compression, str(predictor),
                        str(cog).lower(), "AVERAGE" if average else "NEAREST", *map(str, tile),
                        *([] if zstd_level is None else [str(zstd_level)])],
                       check=True, capture_output=True)
    else:
        options = ["--cog", "--overview", "average" if average else "nearest"] if cog else []
        if zstd_level is not None:
            options.extend(["--zstd-level", zstd_level])
        run(producer, "translate", source, output, "--format", container, "--compression", compression,
            "--predictor", predictor, "--tile", f"{tile[0]},{tile[1]}", *options)


def main_tiff_values(path, tag, expected_type):
    # Inspect stored fields that GDAL's raster API exposes only after interpretation.
    with path.open("rb") as data:
        order = {b"II": "<", b"MM": ">"}[data.read(2)]
        magic, = struct.unpack(order + "H", data.read(2))
        big = magic == 43
        if big:
            assert data.read(4) == struct.pack(order + "HH", 8, 0)
        word = 8 if big else 4
        offset_type = order + ("Q" if big else "I")
        offset, = struct.unpack(offset_type, data.read(word))
        data.seek(offset)
        entries, = struct.unpack(order + ("Q" if big else "H"), data.read(8 if big else 2))
        entry = order + ("HHQ8s" if big else "HHI4s")
        for _ in range(entries):
            current, typ, count, raw = struct.unpack(entry, data.read(struct.calcsize(entry)))
            if current == tag:
                assert typ == expected_type
                fmt = order + str(count) + {3: "H", 12: "d"}[typ]
                size = struct.calcsize(fmt)
                if size <= word:
                    return struct.unpack_from(fmt, raw)
                pos, = struct.unpack(offset_type, raw)
                data.seek(pos)
                return struct.unpack(fmt, data.read(size))
    raise AssertionError((path, tag))


def verify_writer(root, cli_paths, java21, classpath):
    jar = [java21, "-cp", classpath, JAVA_SOURCE]
    outputs = (*cli_paths, jar)
    variants = (("0-UInt8-LZW.tif", "LZW", 2, "CLASSIC", -1),
                ("1-UInt8-DEFLATE.tif", "DEFLATE", 2, "BIGTIFF", 1),
                ("2-UInt8-ZSTD.tif", "NONE", 1, "AUTO", 2),
                ("3-Int8-NONE.tif", "NONE", 1, "AUTO", -1),
                ("4-UInt16-ZSTD.tif", "ZSTD", 2, "BIGTIFF", -1),
                ("5-Int16-LZW.tif", "LZW", 1, "CLASSIC", -1),
                ("6-UInt32-LZW.tif", "LZW", 2, "CLASSIC", -1),
                ("7-Int32-DEFLATE.tif", "DEFLATE", 2, "BIGTIFF", -1),
                ("8-Float32-LZW.tif", "LZW", 3, "CLASSIC", -1),
                ("9-Float64-DEFLATE.tif", "DEFLATE", 3, "BIGTIFF", -1),
                ("10-Float64-ZSTD.tif", "ZSTD", 3, "CLASSIC", -1),
                ("band-crs.tif", "DEFLATE", 3, "CLASSIC", -1),
                ("north-up-matrix.tif", "DEFLATE", 1, "CLASSIC", -1),
                ("shifted-scale-z.tif", "DEFLATE", 3, "BIGTIFF", -1))
    for name, codec, predictor, container, alpha in variants:
        source = root / name
        for number, producer in enumerate(outputs):
            output = root / f"written-{number}-{name}"
            write_copy(output, source, producer, codec, predictor, container, (32, 16))
            result = compare_copy(source, output)
            with output.open("rb") as data:
                big = container == "BIGTIFF"
                assert data.read(4) == (b"II+\0" if big else b"II*\0")
            if alpha >= 0:
                assert main_tiff_values(output, 338, 3) == (alpha,)
            if name in ("north-up-matrix.tif", "shifted-scale-z.tif"):
                assert main_tiff_values(output, 33550, 12)[2] == 2.5
                tiepoint = main_tiff_values(output, 33922, 12)
                assert tiepoint[2] == 0 and tiepoint[5] == (750 if name == "north-up-matrix.tif" else 1000)
            if name == "shifted-scale-z.tif":
                keys = main_tiff_values(output, 34735, 3)
                ids = keys[4:4 + 4 * keys[3]:4]
                assert tuple(sorted(ids)) == ids and ids[0] == 1024
            assert result.GetRasterBand(1).GetBlockSize() == [32, 16]
            assert result.GetRasterBand(1).GetOverviewCount() == 0
            expected_codec = None if codec == "NONE" else codec
            assert result.GetMetadataItem("COMPRESSION", "IMAGE_STRUCTURE") == expected_codec
        print(f"{name}: Java 21 and {len(cli_paths)} CLI(s), {codec}/{predictor} {container}, exact GDAL values and metadata")

    verify_zstd_blocks(root, outputs)
    with serve_ranges(root) as (port, _):
        verify_written_cog(root, port, outputs, cli_paths)
    for cli in cli_paths:
        original = root / "pixel-is-point.tif"
        reject(cli, "same file", "translate", original, original, "--replace")
        reject(cli, "multiple", "translate", original, root / "bad-tile.tif", "--tile", "4,16")
        reject(cli, "predictor", "translate", original, root / "bad-predictor.tif", "--predictor", 2)
        bad_level = root / "bad-level.tif"
        reject(cli, "ZSTD level", "translate", original, bad_level, "--compression", "zstd", "--zstd-level", 4)
        reject(cli, "--compression zstd", "translate", original, bad_level, "--zstd-level", 1)
        assert not bad_level.exists()
        assert not (root / "bad-tile.tif").exists() and not (root / "bad-predictor.tif").exists()
        existing = root / "cog-classic.tif"
        reject(cli, str(existing), "translate", original, existing)

    output = root / "large-output.tif"
    failure = subprocess.run([*jar, "--write-large", output, "CLASSIC"], capture_output=True, text=True)
    assert failure.returncode != 0 and "Classic TIFF cannot address" in failure.stderr and not output.exists()
    subprocess.run([*jar, "--write-large", output, "AUTO"], check=True, capture_output=True)
    actual = gdal.Open(str(output))
    band = actual.GetRasterBand(1)
    offset = int(band.GetMetadataItem("BLOCK_OFFSET_63_64", "TIFF"))
    assert offset > 1 << 32 and band.ReadRaster(65535, 65536, 1, 1) == bytes([231])
    for cli in cli_paths:
        assert run(cli, "sample", output, "--col", 65535, "--row", 65536).strip() == "231"
    byte_size = output.stat().st_size
    band = actual = None
    output.unlink()
    print(f"Java 21 Writer AUTO: {byte_size} bytes, last tile at {offset}, value 231 in GDAL and {len(cli_paths)} CLI(s); Classic refused")


def verify_zstd_blocks(root, producers):
    # One frame with general matches, long zero runs interspersed with
    # three different distributions of deltas, then incompressible bytes.
    source = root / "zstd-mixed.tif"
    rng = random.Random(8878)
    data = bytearray((i % 251) + 1 for i in range(65536))
    for spread in (2, 6, 16):
        for _ in range(256):
            data.extend(bytes(128))
            data.extend(rng.randint(-spread, spread) & 255 for _ in range(64))
            data.extend(rng.randbytes(64))
    data.extend(rng.randbytes(65536))
    with gdal.GetDriverByName("GTiff").Create(str(source), 256, 1280, 1, gdal.GDT_Byte) as ds:
        ds.GetRasterBand(1).WriteRaster(0, 0, 256, 1280, bytes(data))
    for number, producer in enumerate(producers):
        for level in (1, 2, 3):
            output = root / f"zstd-mixed-{number}-{level}.tif"
            write_copy(output, source, producer, "ZSTD", 1, "BIGTIFF", (256, 1280), zstd_level=level)
            with compare_copy(source, output) as result:
                assert result.GetRasterBand(1).GetBlockSize() == [256, 1280]
                assert result.GetMetadataItem("COMPRESSION", "IMAGE_STRUCTURE") == "ZSTD"
    print("ZSTD levels 1 to 3: GDAL decoded mixed blocks in a single frame")


def verify_overview_validity(root, producers):
    for label, dtype, nodata in (("sentinel", gdal.GDT_Int16, -9999), ("nan", gdal.GDT_Float32, math.nan),
                                  ("absent", gdal.GDT_Float32, None)):
        path = root / f"void-{label}.tif"
        with gdal.GetDriverByName("GTiff").Create(str(path), 513, 511, 1, dtype) as ds:
            ds.SetGeoTransform((2600000, 1, 0, 1200000, 0, -1))
            ds.SetSpatialRef(crs(2056))
            band = ds.GetRasterBand(1)
            band.Fill(800)
            if nodata is not None:
                band.SetNoDataValue(nodata)
                band.WriteRaster(0, 0, 32, 32, struct.pack("=1024d", *([nodata] * 1024)), buf_type=gdal.GDT_Float64)
        for number, producer in enumerate(producers):
            for average in (False, True):
                output = root / f"void-{label}-{number}-{average}.tif"
                write_copy(output, path, producer, "ZSTD" if average else "DEFLATE", 1,
                           "BIGTIFF" if average else "CLASSIC", (128, 128), cog=True, average=average)
                warnings, errors, _ = validate_cog(str(output), check_tiled=True, full_check=True)
                assert not warnings and not errors, (output, warnings, errors)
                with gdal.Open(str(output)) as result:
                    main = result.GetRasterBand(1)
                    assert main.GetOverviewCount() == 3
                    for level, size in enumerate(((513, 511), (257, 256), (129, 128), (65, 64))):
                        b = main if level == 0 else main.GetOverview(level - 1)
                        assert (b.XSize, b.YSize) == size
                        actual = b.GetNoDataValue()
                        assert (math.isnan(actual) if label == "nan" else actual == nodata), (output, level, actual)
                        mask = b.GetMaskBand()
                        edge = 32 >> level
                        for x, y, valid in ((0, 0, nodata is None), (edge - 1, edge - 1, nodata is None),
                                            (edge, 0, True), (size[0] - 1, size[1] - 1, True)):
                            assert mask.ReadRaster(x, y, 1, 1) == bytes([255 if valid else 0])
                            value, = struct.unpack("=d", b.ReadRaster(x, y, 1, 1, buf_type=gdal.GDT_Float64))
                            expected = 800 if valid else nodata
                            assert math.isnan(value) if math.isnan(expected) else value == expected
                        assert b.ComputeRasterMinMax(False) == (800, 800)
    print("COG main image and every overview: numeric, NaN and absent NoData, effective masks and valid extrema")


def verify_stats(root, cli_paths):
    largest = sys.float_info.max
    for i, (dtype, values, expected) in enumerate((
            (gdal.GDT_Float32, [2**60, 3, -2**60], 1),
            (gdal.GDT_Float64, [1e16, 1, -1e16], 1/3),
            (gdal.GDT_Float64, [largest, largest, 5, -largest, -largest], 1),
            (gdal.GDT_Float32, [-9999, math.nan, 3], -4998),
            (gdal.GDT_Float64, [1, math.inf, math.nan], math.inf),
            (gdal.GDT_Float32, [-math.inf, math.inf], math.nan),
            (gdal.GDT_Float64, [math.nan], math.nan))):
        path = root / f"stats-{i}.tif"
        n = len(values)
        with gdal.GetDriverByName("GTiff").Create(str(path), n, 1, 1, dtype) as ds:
            band = ds.GetRasterBand(1)
            band.SetNoDataValue(-9999)
            band.WriteRaster(0, 0, n, 1, struct.pack(f"={n}d", *values), buf_type=gdal.GDT_Float64)
        for cli in cli_paths:
            stats = properties(run(cli, "stats", path, "--window", f"0,0,{n},1"))
            assert int(stats["nan"]) == sum(map(math.isnan, values))
            mean = float(stats["mean"])
            assert math.isnan(mean) if math.isnan(expected) else mean == expected, (values, stats)


def operation_command(producer, action, source, output, argument=None, grid=None, method=None, sentinel=None):
    if isinstance(producer, list):
        if action in ("window", "bounds"):
            return [*producer, "--clip-" + action, source, output, *map(str, argument)]
        return [*producer, "--align", source, grid, output, method.upper(), *([] if sentinel is None else [str(sentinel)])]
    cog = ["--cog", "--tile", "16,16"]
    if action in ("window", "bounds"):
        return [producer, "clip", source, output, "--" + action, ",".join(map(str, argument)), *cog]
    options = [] if sentinel is None else ["--nodata", str(sentinel)]
    return [producer, "align", source, grid, output, method, *options, *cog]


def verify_vertical(root, producers):
    for code in (5728, 5729, 5773, None):
        ref = crs(2056)
        if code:
            ref = osr.SpatialReference()
            ref.SetCompoundCS("LV95 + height", crs(2056), crs(code))
        path = root / f"height-{code}.tif"
        with gdal.GetDriverByName("GTiff").Create(str(path), 4, 4, 1, gdal.GDT_Float32,
                                                  options=["GEOTIFF_VERSION=1.1"]) as ds:
            ds.SetGeoTransform((2600000, 1, 0, 1200000, 0, -1))
            ds.SetSpatialRef(ref)
            band = ds.GetRasterBand(1)
            band.Fill(400)
            band.SetNoDataValue(-9999)
            band.SetDescription("height")
            band.SetUnitType("ft")
            band.SetScale(2)
            band.SetOffset(10)
        with gdal.Open(str(path)) as ds:
            b = ds.GetRasterBand(1)
            assert (b.GetUnitType(), b.GetScale(), b.GetOffset()) == ("ft", 2, 10)
        source = root / "height-5728.tif"
        forms = {fmt: ref.ExportToWkt(["FORMAT=" + fmt]) for fmt in ("WKT1_GDAL", "WKT2_2019")}
        if code == 5773:
            # A bound vertical component declares a height CRS even if its transform is unsupported.
            horizontal = crs(2056).ExportToWkt(["FORMAT=WKT2_2019"])
            vertical = crs(5773).ExportToWkt(["FORMAT=WKT2_2019"])
            target = crs(4979).ExportToWkt(["FORMAT=WKT2_2019"])
            forms["BOUND"] = (f'COMPOUNDCRS["LV95 + EGM96",{horizontal},BOUNDCRS[SOURCECRS[{vertical}],'
                              f'TARGETCRS[{target}],ABRIDGEDTRANSFORMATION["EGM96",METHOD["GravityRelatedHeight to '
                              'Geographic3D"],PARAMETERFILE["Geoid (height correction) model file","egm96_15.gtx"]]]]')
        for fmt, definition in forms.items():
            wkt = root / f"height-{code}-{fmt}.wkt"
            wkt.write_text(definition, encoding="utf-8")
            for number, producer in enumerate(producers):
                out = root / f"height-align-{code}-{number}.tif"
                if isinstance(producer, list):
                    sample = [*producer, "--sample-world", source, "2600000.5", "1199999.5", wkt]
                else:
                    sample = [producer, "sample-world", source, "--xy", "2600000.5,1199999.5", "--wkt", wkt]
                    comparison = properties(run(producer, "compare-crs", source, "--wkt", wkt))
                    assert comparison["vertical"] == {5728: "MATCH", 5729: "DIFFERENT"}.get(code, "UNKNOWN")
                align = operation_command(producer, "align", source, out, grid=path, method="nearest")
                if code in (5729, 5773):
                    for command in ([sample, align] if fmt == "WKT1_GDAL" else [sample]):
                        failed = subprocess.run(command, capture_output=True, text=True)
                        assert failed.returncode and "vertical" in failed.stderr.lower() and not failed.stdout, failed
                    assert not out.exists()
                else:
                    assert float(subprocess.check_output(sample)) == 400
                    if fmt == "WKT1_GDAL":
                        subprocess.run(align, check=True, capture_output=True)
                        compare_copy(source, out).Close()
    print("Declared and absent height CRS: WKT1, WKT2 and GeoKeys")


def verify_band_roles(root, producers):
    path = root / "bgr.tif"
    roles = (gdal.GCI_BlueBand, gdal.GCI_GreenBand, gdal.GCI_RedBand)
    with gdal.GetDriverByName("GTiff").Create(str(path), 4, 4, 3, gdal.GDT_UInt16,
                                              options=["PHOTOMETRIC=MINISBLACK"]) as ds:
        ds.SetSpatialRef(crs(2056))
        ds.SetGeoTransform((2600000, 1, 0, 1200000, 0, -1))
        for i, role in enumerate(roles, 1):
            band = ds.GetRasterBand(i)
            band.Fill(100 * i)
            band.SetColorInterpretation(role)
    with gdal.Open(str(path)) as ds:
        assert tuple(ds.GetRasterBand(i).GetColorInterpretation() for i in range(1, 4)) == roles
    for source in (path, root / "height-5728.tif", root / "height-None.tif"):
        for number, producer in enumerate(producers):
            output = root / f"roles-{source.stem}-{number}.tif"
            write_copy(output, source, producer, "DEFLATE", 1, "CLASSIC", (16, 16))
            compare_copy(source, output).Close()
            clip = root / f"clip-{output.name}"
            subprocess.run(operation_command(producer, "window", source, clip, (0, 0, 4, 4)),
                           check=True, capture_output=True)
            compare_copy(source, clip).Close()
            if source == path:
                aligned = root / f"aligned-{output.name}"
                subprocess.run(operation_command(producer, "align", path, aligned, grid=path, method="nearest"),
                               check=True, capture_output=True)
                compare_copy(path, aligned).Close()
    print("GDAL units, scales, offsets and BGR roles survive copy, clip and alignment")


def verify_geographic(root, producers):
    for version in ("1.0", "1.1"):
        path = root / f"wgs84-{version}.tif"
        with gdal.GetDriverByName("GTiff").Create(str(path), 4, 4, 1, gdal.GDT_UInt16,
                                                  options=["GEOTIFF_VERSION=" + version]) as ds:
            ds.SetGeoTransform((7.5, 0.01, 0, 47.1, 0, -0.01))
            ds.SetSpatialRef(crs(4326))
            ds.GetRasterBand(1).Fill(42)
        for number, producer in enumerate(producers):
            out = root / f"4326-{version}-{number}.tif"
            subprocess.run(operation_command(producer, "align", path, out, grid=path, method="nearest"),
                           check=True, capture_output=True)
            compare_copy(path, out).Close()


def verify_written_cog(root, port, outputs, cli_paths):
    original = gdal.Open(str(root / "cog-big.tif"))
    path = root / "cog-for-writer.tif"
    dataset = gdal.GetDriverByName("GTiff").CreateCopy(str(path), original)
    band = dataset.GetRasterBand(1)
    # All-invalid and partially valid cells with real odd-sized edges.
    band.WriteRaster(0, 0, 2, 2, struct.pack("=4f", -9999, math.nan, math.inf, -9999))
    band.WriteRaster(2, 0, 2, 1, struct.pack("=2f", -9999, -10))
    width, height = dataset.RasterXSize, dataset.RasterYSize
    samples = struct.unpack(f"={width * height}f", band.ReadRaster(buf_type=gdal.GDT_Float32))
    band = None
    dataset.Close()
    plans = [("LZW", 3, "CLASSIC", False, None), ("ZSTD", 3, "BIGTIFF", True, None),
             ("ZSTD", 3, "CLASSIC", False, 1), ("ZSTD", 3, "BIGTIFF", True, 2),
             ("DEFLATE", 1, "AUTO", True, None), ("NONE", 1, "CLASSIC", False, None)]
    for codec, predictor, container, average, zstd_level in plans:
        for number, producer in enumerate(outputs):
            output = root / f"own-cog-{number}-{codec}-{zstd_level}.tif"
            write_copy(output, path, producer, codec, predictor, container, (128, 128), cog=True, average=average,
                       zstd_level=zstd_level)
            result = compare_copy(path, output)
            if zstd_level is not None:
                assert result.GetMetadataItem("COMPRESSION", "IMAGE_STRUCTURE") == "ZSTD"
            warnings, errors, details = validate_cog(str(output), check_tiled=True, full_check=True)
            assert not warnings and not errors, (output, warnings, errors)
            ifds, offsets = details["ifd_offsets"], details["data_offsets"]
            assert ifds["main"] < ifds["overview_0"] < ifds["overview_1"] < offsets["overview_1"]
            assert offsets["overview_1"] < offsets["overview_0"] < offsets["main"]
            main_band = result.GetRasterBand(1)
            assert main_band.GetOverviewCount() == 2
            data, w, h = samples, width, height
            for level in range(2):
                next_w, next_h = (w + 1) // 2, (h + 1) // 2
                if average:
                    expected = []
                    for y in range(0, h, 2):
                        for x in range(0, w, 2):
                            cell = [data[j * w + i] for j in range(y, min(y + 2, h)) for i in range(x, min(x + 2, w))
                                    if math.isfinite(data[j * w + i]) and data[j * w + i] != -9999]
                            expected.append(math.fsum(cell) / len(cell) if cell else -9999)
                else:
                    expected = [data[y * w + x] for y in range(0, h, 2) for x in range(0, w, 2)]
                raw = struct.pack(f"={len(expected)}f", *expected)
                overview = main_band.GetOverview(level)
                assert (overview.XSize, overview.YSize) == (next_w, next_h)
                assert overview.ReadRaster() == raw, (output, level, average)
                data, w, h = struct.unpack(f"={len(expected)}f", raw), next_w, next_h
            url = f"http://127.0.0.1:{port}/{output.name}"
            for cli in cli_paths:
                sample = float(run(cli, "sample", url, "--col", w - 1, "--row", h - 1, "--overview", 1))
                assert struct.pack("=f", sample) == struct.pack("=f", data[-1])
        print(f"{codec}: GDAL full COG validation, exact 2x2 {'average' if average else 'nearest'} overviews, HTTP read")
    small = root / "small-cog.tif"
    write_copy(small, root / "pixel-is-point.tif", cli_paths[-1], "DEFLATE", 3, "AUTO", (128, 128), cog=True)
    reference = compare_copy(root / "pixel-is-point.tif", small)
    assert reference.GetRasterBand(1).GetOverviewCount() == 0
    warnings, errors, _ = validate_cog(str(small), check_tiled=True, full_check=True)
    assert not warnings and not errors, (small, warnings, errors)
    rgba = root / "georeferenced-rgba.tif"
    reference = gdal.Open(str(root / "2-UInt8-ZSTD.tif"))
    dataset = gdal.GetDriverByName("GTiff").CreateCopy(str(rgba), reference)
    dataset.SetSpatialRef(crs(2056))
    dataset.SetGeoTransform((ORIGIN[0], STEP[0], 0, ORIGIN[1], 0, STEP[1]))
    dataset.Close()
    for number, producer in enumerate(outputs):
        output = root / f"own-rgba-cog-{number}.tif"
        write_copy(output, rgba, producer, "ZSTD", 2, "AUTO", (16, 16), cog=True)
        result = compare_copy(rgba, output)
        warnings, errors, _ = validate_cog(str(output), check_tiled=True, full_check=True)
        assert not warnings and not errors
        assert result.GetRasterBand(4).GetColorInterpretation() == gdal.GCI_AlphaBand
        for index in range(1, 5):
            samples = reference.GetRasterBand(index).ReadRaster()
            band = result.GetRasterBand(index)
            assert band.GetOverviewCount() == 2
            for level, stride in enumerate((2, 4)):
                expected = bytes(samples[y * WIDTH + x] for y in range(0, HEIGHT, stride)
                                 for x in range(0, WIDTH, stride))
                assert band.GetOverview(level).ReadRaster() == expected
    print("RGBA: GDAL COG validation and exact nearest overviews for every band, including alpha")

    extreme = root / "extreme-average.tif"
    dataset = gdal.GetDriverByName("GTiff").Create(str(extreme), 17, 17, 1, gdal.GDT_Float64)
    dataset.SetSpatialRef(crs(2056))
    dataset.SetGeoTransform((ORIGIN[0], STEP[0], 0, ORIGIN[1], 0, STEP[1]))
    big, maximum = float(2**90), sys.float_info.max
    values = (big, 1, maximum, maximum, -big, 1, maximum, maximum)
    dataset.GetRasterBand(1).WriteRaster(0, 0, 4, 2, struct.pack("=8d", *values))
    dataset.Close()
    for number, producer in enumerate(outputs):
        output = root / f"extreme-average-{number}.tif"
        write_copy(output, extreme, producer, "DEFLATE", 3, "AUTO", (16, 16), cog=True, average=True)
        result = compare_copy(extreme, output)
        band = result.GetRasterBand(1).GetOverview(0)
        assert band.ReadRaster(0, 0, 2, 1) == struct.pack("=2d", 0.5, maximum)
    print("Float64: exact averages across cancellation and intermediate overflow")


def operation_grid(path, width, height, transform, dtype=gdal.GDT_Float64, values=None,
                   no_data=None, epsg=2056, point=False):
    dataset = gdal.GetDriverByName("GTiff").Create(str(path), width, height, 1, dtype)
    dataset.SetGeoTransform(transform)
    if epsg is not None:
        dataset.SetSpatialRef(crs(epsg))
    if point:
        dataset.SetMetadataItem("AREA_OR_POINT", "Point")
    if values is not None:
        band = dataset.GetRasterBand(1)
        code = "I" if dtype == gdal.GDT_UInt32 else "d"
        band.WriteRaster(0, 0, width, height, struct.pack(f"={len(values)}{code}", *values))
        band.SetDescription("Höhe")
        band.SetScale(0.5)
        band.SetOffset(100)
        if no_data is not None:
            band.SetNoDataValue(no_data)
        band = None
    dataset.Close()
    return gdal.Open(str(path))


def check_operation(path, source, transform, width, height, data, dtype, no_data):
    result = gdal.Open(str(path))
    assert (result.RasterXSize, result.RasterYSize, result.RasterCount) == (width, height, source.RasterCount)
    assert result.GetGeoTransform() == transform
    assert result.GetSpatialRef().IsSame(source.GetSpatialRef())
    assert result.GetMetadataItem("AREA_OR_POINT") == source.GetMetadataItem("AREA_OR_POINT")
    for index in range(1, result.RasterCount + 1):
        actual, original = result.GetRasterBand(index), source.GetRasterBand(index)
        assert actual.DataType == dtype
        assert actual.GetColorInterpretation() == original.GetColorInterpretation()
        assert actual.GetDescription() == original.GetDescription()
        assert actual.GetScale() == original.GetScale() and actual.GetOffset() == original.GetOffset()
        if no_data is not None and math.isnan(no_data):
            assert math.isnan(actual.GetNoDataValue())
        else:
            assert actual.GetNoDataValue() == no_data
    assert result.ReadRaster() == data, (path, dtype)
    warnings, errors, _ = validate_cog(str(path), full_check=True)
    assert not warnings and not errors, (path, warnings, errors)


def warp_grid(source, target, method, dtype, no_data):
    x, dx, _, y, _, dy = target.GetGeoTransform()
    width, height = target.RasterXSize, target.RasterYSize
    return gdal.Warp("", source, format="MEM", outputBounds=(x, y + dy * height, x + dx * width, y),
                     width=width, height=height, outputType=dtype, resampleAlg=method, dstNodata=no_data,
                     errorThreshold=0)


def verify_masks(root, cli_paths):
    path = root / "mask-grid.tif"
    w, h = 65, 35
    grid = (2600000, .5, 0, 1200000, 0, -.5)
    raw = bytes(99 if i % w < 16 else i % 17 for i in range(w*h))
    bits = bytes(255 if i % 3 else 0 for i in range(w*h))
    valid = sum(bool(m) and v != 99 for v, m in zip(raw, bits))
    with gdal.config_option("GDAL_TIFF_INTERNAL_MASK", "YES"):
        with gdal.GetDriverByName("GTiff").Create(str(path), w, h, 1, gdal.GDT_Byte) as d:
            d.SetGeoTransform(grid)
            d.SetSpatialRef(crs(2056))
            b = d.GetRasterBand(1)
            b.SetNoDataValue(99)
            b.WriteRaster(0, 0, w, h, raw)
            b.CreateMaskBand(gdal.GMF_PER_DATASET)
            b.GetMaskBand().WriteRaster(0, 0, w, h, bits)
    overflow = root / "overflow.tif"
    operation_grid(overflow, 9, 1, grid, values=[1e100, 1, 1e50, -1e100, -1e50, 1e308, 1e308, -1e308, -1e308]).Close()
    with serve_ranges(root) as (port, ranges):
        for i, cli in enumerate(cli_paths):
            assert float(properties(run(cli, "stats", overflow, "--window", "0,0,9,1", "--valid-only"))["mean"]) == 1/9
            out = root / f"masked-{i}.tif"
            run(cli, "translate", f"http://127.0.0.1:{port}/{path.name}", out, "--cog", "--sparse",
                "--tile", "16,16", "--format", "bigtiff", "--threads", 4)
            assert not validate_cog(str(out), full_check=True)[1]
            with gdal.Open(str(out)) as result:
                b = result.GetRasterBand(1)
                assert not b.GetMetadataItem("BLOCK_OFFSET_0_0", "TIFF")
                assert b.GetOverviewCount() == 3
                for level in range(4):
                    band = b if level == 0 else b.GetOverview(level - 1)
                    step = 1 << level
                    assert band.GetMaskFlags() == gdal.GMF_PER_DATASET
                    assert band.GetNoDataValue() == 99
                    for source, target in ((raw, band), (bits, band.GetMaskBand())):
                        assert target.ReadRaster() == bytes(source[y*w+x] for y in range(0,h,step)
                                                            for x in range(0,w,step))
            assert properties(run(cli, "info", out, "--overview", 0))["hasMask"] == "true"
            stats = properties(run(cli, "stats", out, "--window", "0,0,65,35", "--valid-only"))
            assert int(stats["samples"]) == valid
            reject(cli, "same file", "translate", path, out, "--mask", out, "--replace")
    print("Explicit masks, sparse BigTIFF, HTTP and all COG levels match GDAL")
    verify_compression(root, cli_paths, path)


def verify_mosaic(root, producers):
    left, right = root / "west.tif", root / "east.tif"
    grid = (2600000, 0.5, 0, 1200000, 0, -0.5)
    first = operation_grid(left, 19, 18, grid, values=[1 + 2**-30] * 342, no_data=-1, point=True)
    second = operation_grid(right, 22, 16, (2600008, 0.5, 0, 1199998, 0, -0.5),
                            values=[-2, 7] * 176, no_data=-2, point=True)
    directory = root / "index-inputs"
    directory.mkdir()
    shutil.copyfile(left, directory / "1.tif")
    shutil.copyfile(right, directory / "2.tiff")
    reference = gdal.BuildVRT("", [first, second], VRTNodata=-42)
    raw = reference.ReadRaster()
    for i, producer in enumerate(producers):
        output = root / f"mosaic-{i}.tif"
        if isinstance(producer, list):
            subprocess.run([*producer, "--mosaic", output, left, right], check=True)
        else:
            run(producer, "mosaic", output, left, right, "--cog", "--tile", "16,16", "--threads", 3, "--nodata", -42)
            reject(producer, "worker", "mosaic", output, left, "--threads", 0)
            reject(producer, "same file", "mosaic", right, left, right, "--replace")
            index = root / f"virtual-{i}.ridx"
            run(producer, "index", directory, index)
            virtual = root / f"virtual-{i}.tif"
            run(producer, "translate", index, virtual, "--tile", "16,16", "--threads", 3)
            check_operation(virtual, first, grid, 38, 20,
                            gdal.BuildVRT("", [first, second], VRTNodata=-1).ReadRaster(), gdal.GDT_Float64, -1)
            reject(producer, "same file", "clip", index, index, "--window", "0,0,1,1", "--replace")
        check_operation(output, first, grid, 38, 20, raw, gdal.GDT_Float64, -42)
        with gdal.Open(str(output)) as result:
            main = result.GetRasterBand(1)
            assert main.GetOverviewCount() == 2
            for level, size in enumerate(((38, 20), (19, 10), (10, 5))):
                band = main if not level else main.GetOverview(level - 1)
                assert (band.XSize, band.YSize) == size and band.GetNoDataValue() == -42
                expected = [v for j, v in enumerate(struct.unpack("=760d", raw))
                            if (j % 38) % (2**level) == 0 and (j // 38) % (2**level) == 0]
                assert band.ReadRaster() == struct.pack(f"={len(expected)}d", *expected)
                assert band.GetMaskBand().ReadRaster() == bytes(255 if v != -42 else 0 for v in expected)
                assert band.ComputeRasterMinMax(False) == (1 + 2**-30, 7 if level == 0 else 1 + 2**-30)
    rgba = root / "georeferenced-rgba.tif"
    for i, cli in enumerate(producers[:-1]):
        output = root / f"mosaic-rgba-{i}.tif"
        run(cli, "mosaic", output, rgba, rgba, "--tile", "16,16")
        compare_copy(rgba, output)
        reject(cli, "Incompatible", "mosaic", output, left, rgba)
    print("Parallel mosaic: GDAL VRT, Float64, PixelIsPoint, COG masks and values at every level")


def verify_jpeg(root, producers):
    width, height = 131, 97
    path = root / "rgb.tif"
    grid = (2607000, 0.1, 0, 1229000, 0, -0.1)
    driver = gdal.GetDriverByName("GTiff")
    planes = [bytes(value(x, y) for y in range(height) for x in range(width))
              for value in (lambda x, y: 20 + x, lambda x, y: 50 + y, lambda x, y: 235 - (x + y) // 2)]
    with driver.Create(str(path), width, height, 3) as ds:
        ds.SetGeoTransform(grid)
        ds.SetSpatialRef(crs(2056))
        for c, values in enumerate(planes):
            ds.GetRasterBand(c + 1).WriteRaster(0, 0, width, height, values)

    def check_decode(producer, name, ds, level=-1):
        # Same stream, different IDCT rounding and chroma interpolation.
        bands = [ds.GetRasterBand(i) for i in (1, 2, 3)]
        if level >= 0:
            bands = [b.GetOverview(level) for b in bands]
        expected = bytes(value for pixel in zip(*(b.ReadRaster() for b in bands)) for value in pixel)
        if isinstance(producer, list):
            args = [*producer, name, "0", "0", str(bands[0].XSize), str(bands[0].YSize)]
            actual = subprocess.check_output(args + ([str(level)] if level >= 0 else []))
        elif level == -1:
            copy = root / "decoded.tif"
            run(producer, "translate", name, copy, "--replace")
            with gdal.Open(str(copy)) as decoded:
                actual = decoded.ReadRaster(buf_pixel_space=3, buf_line_space=3 * width, buf_band_space=1)
        else:
            x, y = bands[0].XSize - 1, bands[0].YSize - 1
            value = run(producer, "sample", name, "--col", x, "--row", y, "--band", 2, "--overview", level)
            assert abs(int(value) - expected[-1]) <= 4
            return
        assert len(actual) == len(expected)
        assert max(abs(a - b) for a, b in zip(actual, expected)) <= 4

    with serve_ranges(root) as (port, ranges), gdal.Open(str(path)) as original:
        for mode, photo in enumerate(["RGB", "YCBCR", "YCBCR", "YCBCR"]):
            source = root / f"gdal-jpeg-{mode}.tif"
            options = ["COMPRESS=JPEG", "PHOTOMETRIC=" + photo, f"JPEGTABLESMODE={mode}", "BLOCKYSIZE=32"]
            if mode % 2:
                options += ["BIGTIFF=YES", "ENDIANNESS=BIG", "TILED=YES", "BLOCKXSIZE=32"]
            driver.CreateCopy(str(source), original, options=options).Close()
            with gdal.Open(str(source)) as ds:
                for producer in producers:
                    check_decode(producer, f"http://127.0.0.1:{port}/{source.name}", ds)
        assert ranges
        for i, producer in enumerate(producers):
            out = root / f"jpeg-{i}.tif"
            write_copy(out, path, producer, "JPEG", 1, "BIGTIFF" if i == 1 else "CLASSIC", (32, 32), cog=True)
            warnings, errors, _ = validate_cog(str(out), check_tiled=True, full_check=True)
            assert not warnings and not errors, (warnings, errors)
            assert main_tiff_values(out, 262, 3) == (6,) and main_tiff_values(out, 530, 3) == (2, 2)
            with gdal.Open(str(out)) as ds:
                assert ds.GetGeoTransform() == grid and ds.GetSpatialRef().IsSame(crs(2056))
                assert ds.RasterCount == 3 and ds.GetRasterBand(1).GetOverviewCount() == 3
                for level in range(-1, 3):
                    step = 2 ** (level + 1)
                    for c, values in enumerate(planes):
                        band = ds.GetRasterBand(c + 1)
                        assert band.GetColorInterpretation() == gdal.GCI_RedBand + c
                        if level >= 0:
                            band = band.GetOverview(level)
                        assert band.GetNoDataValue() is None and band.GetMaskFlags() == gdal.GMF_ALL_VALID
                        target = [values[y * width + x] for y in range(0, height, step) for x in range(0, width, step)]
                        decoded = band.ReadRaster()
                        assert len(decoded) == len(target)
                        # Lossy encoding of a smooth gradient, including partial edge tiles.
                        delta = [abs(a - b) for a, b in zip(decoded, target)]
                        assert max(delta) <= 12 and sum(delta) / len(delta) <= 3, (level, c, max(delta))
                    check_decode(producer, out, ds, level)
            if not isinstance(producer, list):
                reject(producer, "JPEG quality", "translate", path, out, "--compression", "jpeg",
                       "--jpeg-quality", 0, "--replace")
                reject(producer, "--jpeg-quality", "translate", path, out, "--jpeg-quality", 70)
                reject(producer, "Worker count", "translate", path, out, "--threads", 0, "--replace")
                sizes = []
                for quality in [35, 65, 95]:
                    run(producer, "translate", path, out, "--compression", "jpeg", "--jpeg-quality", quality,
                        "--replace", "--threads", 3, "--tile", "32,32")
                    with gdal.Open(str(out)) as encoded:
                        # GDAL recognises the quality from the stored quantization tables.
                        assert encoded.GetMetadataItem("JPEG_QUALITY", "IMAGE_STRUCTURE") == str(quality)
                    sizes.append(out.stat().st_size)
                assert sizes[0] < sizes[1] < sizes[2], sizes
    print("JPEG: RGB/YCbCr, GDAL tables 0-3 over HTTP, quality, COG colour and edges at every level")


def verify_compression(root, cli_paths, path):
    wide = root / "thin.tif"
    with gdal.GetDriverByName("GTiff").Create(str(wide), 4194304, 1, 1, gdal.GDT_Float32,
                                              options=["TILED=YES", "SPARSE_OK=YES"]) as d:
        pass
    choices = []
    for i, cli in enumerate(cli_paths):
        thin = root / f"thin-{i}.tif"
        reject(cli, "Classic TIFF", "translate", wide, thin, "--compression", "none", "--format", "classic")
        assert not thin.exists()
        run(cli, "translate", wide, thin, "--compression", "auto", "--format", "classic", "--sparse")
        assert thin.stat().st_size < 150000
        with gdal.Open(str(wide)) as src, gdal.Open(str(thin)) as dst:
            assert dst.ReadRaster() == src.ReadRaster()
            assert dst.GetRasterBand(1).GetBlockSize() == [256, 256]
        out = root / f"auto-{i}.tif"
        report = properties(run(cli, "compression", path, "--cog", "--sparse"))
        choices.append(report["rank.1"])
        assert len(report) == 22 and all("JPEG" not in item for item in report.values())
        codec, level, predictor, side, samples, size, score = report["rank.1"].split(",")
        run(cli, "translate", path, out, "--compression", "auto", "--sparse", "--cog", "--threads", 2)
        assert not validate_cog(str(out), full_check=True)[1]
        with gdal.Open(str(path)) as src, gdal.Open(str(out)) as dst:
            a, b = src.GetRasterBand(1), dst.GetRasterBand(1)
            assert a.ReadRaster() == b.ReadRaster() and a.GetMaskBand().ReadRaster() == b.GetMaskBand().ReadRaster()
            assert a.GetNoDataValue() == b.GetNoDataValue() and b.GetBlockSize() == [int(side)] * 2
            assert dst.GetMetadata("IMAGE_STRUCTURE").get("COMPRESSION", "NONE") == codec
            assert dst.GetGeoTransform() == src.GetGeoTransform() and dst.GetSpatialRef().IsSame(src.GetSpatialRef())
        before = out.read_bytes()
        for flag, value in [("--tile", "16,16"), ("--predictor", 1), ("--jpeg-quality", 90), ("--zstd-level", 3)]:
            reject(cli, "compression", "translate", path, out, "--compression", "auto", flag, value, "--replace")
            assert out.read_bytes() == before
    assert len(set(choices)) == 1
    print("Automatic lossless compression: choices, mask, metadata, COG and conflicts checked")
    profiles = {}
    with serve_ranges(root) as (port, ranges):
        for profile in ("fast", "size", "balanced", "read", "cloud"):
            for i, cli in enumerate(cli_paths):
                out = root / f"{profile}-{i}.tif"
                ranking = properties(run(cli, "compression", path, "--profile", profile, "--cog", "--sparse"))
                choice = ranking["rank.1"]
                assert profiles.setdefault(profile, choice) == choice
                if profile == "balanced":
                    assert choice == choices[0]
                codec, _, _, side, _, _, _ = choice.split(",")
                run(cli, "translate", path, out, "--profile", profile, "--threads", 2, "--sparse", "--cog")
                with gdal.Open(str(path)) as a, gdal.Open(str(out)) as b:
                    assert a.ReadRaster() == b.ReadRaster()
                    assert a.GetRasterBand(1).GetMaskBand().ReadRaster() == b.GetRasterBand(1).GetMaskBand().ReadRaster()
                    assert b.GetRasterBand(1).GetBlockSize() == [int(side)] * 2
                    assert b.GetMetadata("IMAGE_STRUCTURE").get("COMPRESSION", "NONE") == codec
                if profile == "cloud":
                    url = f"http://127.0.0.1:{port}/{out.name}"
                    args = ("--window", "12,2,52,33", "--valid-only")
                    assert run(cli, "stats", out, *args) == run(cli, "stats", url, *args)
                    before = out.read_bytes()
                    reject(cli, "automatic", "translate", path, out, "--compression", "jpeg",
                           "--profile", "cloud", "--replace")
                    assert out.read_bytes() == before
    print("All lossless profiles match the selected layouts and preserve masked data")


def verify_focal(root, cli_paths):
    grid = (2607000, 1, 0, 1229000, 0, -1)
    path = root / "focal-source.tif"
    width, height = 271, 33
    cells = [float(i % 91) if i % 13 else -9999 for i in range(width * height)]
    mask = bytes(255 if i % 19 else 0 for i in range(len(cells)))
    with gdal.config_option("GDAL_TIFF_INTERNAL_MASK", "YES"):
        operation_grid(path, width, height, grid, values=cells, no_data=-9999).Close()
        with gdal.Open(str(path), gdal.GA_Update) as d:
            d.CreateMaskBand(gdal.GMF_PER_DATASET)
            d.GetRasterBand(1).GetMaskBand().WriteRaster(0, 0, width, height, mask)

    def neighbours(x, y, radius):
        for j in range(max(0, y-radius), min(height, y+radius+1)):
            for i in range(max(0, x-radius), min(width, x+radius+1)):
                yield j*width+i, (x-i)**2 + (y-j)**2

    def fill(p):
        if mask[p] and cells[p] != -9999:
            return cells[p]
        pairs = [(cells[q], 1/d2) for q, d2 in neighbours(p % width, p // width, 2)
                 if mask[q] and cells[q] != -9999 and 0 < d2 <= 4]
        return math.fsum(v*w for v, w in pairs) / math.fsum(w for _, w in pairs)

    filled = [fill(p) for p in range(len(cells))]
    expected = []
    for y in range(height):
        for x in range(width):
            row = y*width
            values = [filled[q] for q, _ in neighbours(x, y, 1)]
            diff = (filled[row+x+1] if x+1 < width else 0) - (filled[row+x-1] if x else 0)
            expected.append(math.fsum(values)/len(values) + diff)
    with serve_ranges(root) as (port, ranges):
        for i, cli in enumerate(cli_paths):
            target = root / f"focal-{i}.tif"
            url = f"http://127.0.0.1:{port}/{path.name}"
            formula = "focalMean(fillNoData(A,2),1)+convolve(fillNoData(A,2),K)"
            run(cli, "calc", target, formula, f"A={url}", "--kernel", "K=1,0,-1", "--threads", 4,
                "--tile", "32,32", "--compression", "zstd", "--predictor", 3, "--cog")
            with gdal.Open(str(target)) as d:
                assert d.GetGeoTransform() == grid and d.GetSpatialRef().IsSame(crs(2056))
                assert math.isnan(d.GetRasterBand(1).GetNoDataValue())
                actual = struct.unpack(f"={len(cells)}d", d.ReadRaster())
                assert max(abs(a-b) for a,b in zip(actual, expected)) < 1e-12 and all(map(math.isfinite, actual))
            reject(cli, "odd kernel", "calc", target, formula, f"A={path}", "--kernel", "K=1,2", "--replace")
    print("Focal: nested HTTP, masks, IDW, convolution, parallel ZSTD COG checked analytically")


def verify_calc(root, producers):
    grid = (2607000, 1, 0, 1229000, 0, -1)
    dom, dtm = root / "dom.tif", root / "dtm.tif"
    operation_grid(dom, 17, 2, grid, values=[101.5, 81, -9999, 150] * 8 + [10, 22], no_data=-9999)
    operation_grid(dtm, 17, 2, grid, gdal.GDT_UInt32, [100, 90, 110, 999] * 8 + [6, 21], 999)
    formula = "max(0, DOM - DTM)"
    with serve_ranges(root) as (port, ranges):
        url = f"http://127.0.0.1:{port}/{dtm.name}"
        for i, producer in enumerate(producers):
            target = root / f"calculated-{i}.tif"
            if isinstance(producer, list):
                subprocess.run([*producer, "--calc", target, dom, url, formula], check=True)
            else:
                run(producer, "calc", target, formula, f"DOM={dom}", f"DTM={url}", "--cog", "--tile", "16,16")
                reject(producer, "Unknown raster", "calc", target, "X", f"DOM={dom}", "--replace")
            ds = gdal.Open(str(target))
            assert ds.GetGeoTransform() == grid and ds.GetSpatialRef().IsSame(crs(2056))
            band = ds.GetRasterBand(1)
            assert ds.RasterCount == 1 and band.DataType == gdal.GDT_Float64
            assert band.GetScale() is None and band.GetOffset() is None and not band.GetDescription()
            assert math.isnan(band.GetNoDataValue()) and band.GetOverviewCount() == 1
            expected = [1.5, 0, math.nan, math.nan] * 8 + [4, 1]
            for level, values in [(band, expected), (band.GetOverview(0), expected[:17:2])]:
                assert math.isnan(level.GetNoDataValue())
                for a, b in zip(struct.unpack(f"={len(values)}d", level.ReadRaster()), values):
                    assert a == b or math.isnan(a) and math.isnan(b)
                assert level.GetMaskBand().ReadRaster() == bytes(0 if math.isnan(x) else 255 for x in values)
        assert ranges
    print("calc: local DOM minus HTTP DTM, raw values, NoData and overview")


def verify_operations(root, cli_paths, java21, classpath):
    jar = [java21, "-cp", classpath, JAVA_SOURCE]
    producers = (*cli_paths, jar)
    w, n = 2607400.125, 1228500.75
    numeric = root / "operations-numeric.tif"
    source = operation_grid(numeric, 5, 3, (w + 2, 1, 0, n, 0, -1), point=True, no_data=-9999,
                            values=[-7, -9999, -6, -9999, -8, -2, -9, -3, -5, -4, -1, -9, -9999, -9999, -10])
    max_ref = root / "target-max.tif"
    max_grid = operation_grid(max_ref, 4, 3, (w, 2, 0, n + 2, 0, -2))
    max_expected = [-9999, -9999, -9999, -9999, -9999, -2, -3, -4, -9999, -1, -9999, -10]
    max_bytes = struct.pack("=12d", *max_expected)
    # GDAL Max extends the edge for this Warp. The overlapping cells use the same aggregation.
    warped_max = warp_grid(source, max_grid, "max", gdal.GDT_Float64, -9999)
    assert warped_max.ReadRaster(1, 1, 3, 2) == struct.pack("=6d", -2, -3, -4, -1, -9999, -10)

    smooth = root / "operations-smooth.tif"
    smooth_source = operation_grid(smooth, 4, 4, (w, 1, 0, n, 0, -1),
                                   values=[100 + (i * i + j * i) / 8 + 2**-25 for j in range(4) for i in range(4)])
    bilinear_ref = root / "target-bilinear.tif"
    bilinear_grid = operation_grid(bilinear_ref, 2, 2, (w + 0.25, 1, 0, n - 0.25, 0, -1))
    bilinear = warp_grid(smooth_source, bilinear_grid, "bilinear", gdal.GDT_Float64, math.nan).ReadRaster()
    fractional_ref = root / "target-fractional.tif"
    fractional = operation_grid(fractional_ref, 1, 1, (w + 2.5, 1, 0, n - 0.5, 0, -1))

    unsigned = root / "operations-uint32.tif"
    uint_source = operation_grid(unsigned, 3, 2, (w, 1, 0, n, 0, -1), dtype=gdal.GDT_UInt32,
                                 values=[4294967295, 2147483648, 0, 8, 4, 101])
    nearest_ref = root / "target-nearest.tif"
    nearest_grid = operation_grid(nearest_ref, 4, 2, (w - 1, 1, 0, n, 0, -1))
    nearest = warp_grid(uint_source, nearest_grid, "near", gdal.GDT_UInt32, 17).ReadRaster()
    assert nearest == struct.pack("=8I", 17, 4294967295, 2147483648, 0, 17, 8, 4, 101)

    rgba = root / "georeferenced-rgba.tif"
    rgb_source = gdal.Open(str(rgba))
    x, dx, _, y, _, dy = rgb_source.GetGeoTransform()
    rgb_ref = root / "target-rgba.tif"
    rgb_grid = operation_grid(rgb_ref, 2, 2, (x + dx, dx, 0, y + dy, 0, dy))
    rgb_expected = rgb_source.ReadRaster(1, 1, 2, 2)

    wkt = root / "point-coordinates.wkt"
    wkt.write_text(crs(2056).ExportToWkt(["FORMAT=WKT2_2019"]), encoding="utf-8")
    unknown_ref = root / "target-no-crs.tif"
    operation_grid(unknown_ref, 4, 3, max_grid.GetGeoTransform(), epsg=None).Close()
    other_ref = root / "target-other-crs.tif"
    operation_grid(other_ref, 4, 3, max_grid.GetGeoTransform(), epsg=3857).Close()
    wrong_wkt = root / "coordinates-other.wkt"
    wrong_wkt.write_text(crs(3857).ExportToWkt(["FORMAT=WKT2_2019"]), encoding="utf-8")

    operations = (
        ("window", numeric, source, (1, 1, 3, 2), None, None, None,
         (w + 3, 1, 0, n - 1, 0, -1), 3, 2, source.ReadRaster(1, 1, 3, 2), gdal.GDT_Float64, -9999),
        ("bounds", numeric, source, (w - 4, n - 1.25, w + 4.25, n + 2), None, None, None,
         (w + 2, 1, 0, n, 0, -1), 3, 2, source.ReadRaster(0, 0, 3, 2), gdal.GDT_Float64, -9999),
        ("align", numeric, source, None, max_ref, "max", None, max_grid.GetGeoTransform(),
         4, 3, max_bytes, gdal.GDT_Float64, -9999),
        ("align", smooth, smooth_source, None, bilinear_ref, "bilinear", None, bilinear_grid.GetGeoTransform(),
         2, 2, bilinear, gdal.GDT_Float64, math.nan),
        ("align", numeric, source, None, fractional_ref, "bilinear", None, fractional.GetGeoTransform(),
         1, 1, struct.pack("=d", -6), gdal.GDT_Float64, -9999),
        ("align", unsigned, uint_source, None, nearest_ref, "nearest", 17, nearest_grid.GetGeoTransform(),
         4, 2, nearest, gdal.GDT_UInt32, 17),
        ("window", rgba, rgb_source, (1, 1, 2, 2), None, None, None, rgb_grid.GetGeoTransform(),
         2, 2, rgb_expected, gdal.GDT_Byte, None),
        ("align", rgba, rgb_source, None, rgb_ref, "nearest", None, rgb_grid.GetGeoTransform(),
         2, 2, rgb_expected, gdal.GDT_Byte, None),
    )

    with serve_ranges(root) as (port, _):
        def url(path):
            return f"http://127.0.0.1:{port}/{path.name}"

        for number, producer in enumerate(producers):
            for x, y, expected in ((w + 2, n, "-7.0"), (w + 3.5, n - .5, "invalid"),
                                   (w + 7, n, "invalid"), (w + 2, n - 3, "invalid")):
                if isinstance(producer, list):
                    actual = subprocess.check_output([*producer, "--sample-world", url(numeric), str(x), str(y), wkt],
                                                     text=True).strip()
                else:
                    actual = run(producer, "sample-world", url(numeric), "--xy", f"{x},{y}", "--wkt", wkt).strip()
                assert actual == expected, (producer, actual, expected)
            for index, (action, path, original, argument, grid, method, sentinel, geometry,
                        width, height, raw, dtype, no_data) in enumerate(operations):
                output = root / f"operation-{number}-{index}.tif"
                command = operation_command(producer, action, url(path), output, argument, grid, method, sentinel)
                subprocess.run(command, check=True, capture_output=True)
                check_operation(output, original, geometry, width, height, raw, dtype, no_data)
            print(f"R5 producer {number}: georeferenced sampling and eight HTTP-to-COG operations match GDAL/analytic values")

        failed = root / "failed-operation.tif"
        for cli in cli_paths:
            reject(cli, "Horizontal CRS", "sample-world", url(numeric), "--xy", f"{w + 2},{n}", "--wkt", wrong_wkt)
            reject(cli, "Horizontal CRS", "align", url(numeric), unknown_ref, failed, "max")
            reject(cli, "Horizontal CRS", "align", url(numeric), other_ref, failed, "nearest")
            reject(cli, "NoData", "align", url(unsigned), nearest_ref, failed, "nearest")
            reject(cli, "collides", "align", url(unsigned), nearest_ref, failed, "nearest", "--nodata", 0)
            reject(cli, "overlap", "clip", url(numeric), failed, "--bounds", "0,0,1,1")
            reject(cli, "same file", "align", url(numeric), max_ref, max_ref, "max", "--replace")
            assert not failed.exists()

    ambiguous = root / "ambiguous.tif"
    failed = root / "ambiguous-output.tif"
    operation_grid(ambiguous, 8, 1, (2600000, 1.1 * math.ulp(2600000), 0, 1, 0, -1),
                   values=range(20, 28)).Close()
    for producer in producers:
        command = operation_command(producer, "align", ambiguous, failed, grid=ambiguous, method="nearest")
        result = subprocess.run(command, text=True, capture_output=True)
        assert result.returncode and "centres" in result.stderr and not failed.exists()
    verify_operation_edges(root, cli_paths[-1])


def verify_operation_edges(root, cli):
    for index, x in enumerate((1e-17, -1e-17)):
        source = root / f"tiny-weight-source-{index}.tif"
        target = root / f"tiny-weight-target-{index}.tif"
        output = root / f"tiny-weight-output-{index}.tif"
        values = (7 if x < 0 else -9999, -9999, 7 if x > 0 else -9999, -9999)
        operation_grid(source, 4, 1, (-1.5, 1, 0, 1, 0, -1), values=values, no_data=-9999).Close()
        step = 4 * math.ulp(x)
        operation_grid(target, 1, 1, (x - step / 2, step, 0, 1, 0, -1)).Close()
        run(cli, "align", source, target, output, "bilinear")
        assert gdal.Open(str(output)).ReadRaster() == struct.pack("=d", 7)

    source, target, output = (root / f"underflow-{name}.tif" for name in ("source", "target", "output"))
    tiny = 1e-170
    step = 4 * math.ulp(tiny)
    operation_grid(target, 1, 1, (tiny - step / 2, step, 0, -tiny + step / 2, 0, -step)).Close()
    values = [-9999] * 16
    values[10] = 7
    operation_grid(source, 4, 4, (-1.5, 1, 0, 1.5, 0, -1), values=values, no_data=-9999).Close()
    run(cli, "align", source, target, output, "bilinear")
    assert gdal.Open(str(output)).ReadRaster() == struct.pack("=d", 7)
    values[5], values[10] = 0, sys.float_info.max
    operation_grid(source, 4, 4, (-1.5, 1, 0, 1.5, 0, -1), values=values, no_data=-9999).Close()
    run(cli, "align", source, target, output, "bilinear", "--replace")
    actual, = struct.unpack("=d", gdal.Open(str(output)).ReadRaster())
    expected = sys.float_info.max * tiny * tiny
    assert abs(actual - expected) <= 2 * math.ulp(expected)
    minimum = math.ulp(0.0)
    operation_grid(source, 2, 1, (-1.5, 3, 0, 1, 0, -1), values=[-9999, 7], no_data=-9999).Close()
    operation_grid(target, 1, 1, (0, 2 * minimum, 0, 1, 0, -1)).Close()
    run(cli, "align", source, target, output, "bilinear", "--replace")
    assert gdal.Open(str(output)).ReadRaster() == struct.pack("=d", 7)

    source, target, output = (root / f"product-{name}.tif" for name in ("source", "target", "output"))
    operation_grid(source, 2, 1, (0, 1, 0, 1, 0, -1),
                   values=(13510798882111492, -4503599627370497)).Close()
    operation_grid(target, 1, 1, (0.75, 1, 0, 1, 0, -1)).Close()
    run(cli, "align", source, target, output, "bilinear")
    assert gdal.Open(str(output)).ReadRaster() == struct.pack("=d", 0.25)

    source, target, output = (root / f"decimal-{name}.tif" for name in ("source", "target", "output"))
    reference = operation_grid(source, 8, 2, (0, 0.05, 0, 1, 0, -0.05), values=range(16), no_data=-9999)
    grid = operation_grid(target, 1, 1, (0.3, 0.1, 0, 1, 0, -0.1))
    expected = struct.pack("=d", 15)
    assert warp_grid(reference, grid, "max", gdal.GDT_Float64, -9999).ReadRaster() == expected
    run(cli, "align", source, target, output, "max")
    assert gdal.Open(str(output)).ReadRaster() == expected

    source, output = root / "large-pixel-clip.tif", root / "large-pixel-clip-result.tif"
    operation_grid(source, 4, 1, (1e16, 1, 0, 1, 0, -1), values=[2, 4, 6, 8]).Close()
    run(cli, "clip", source, output, "--window", "2,0,2,1")
    result = gdal.Open(str(output))
    assert result.GetGeoTransform() == (1e16 + 2, 1, 0, 1, 0, -1)
    assert result.ReadRaster() == struct.pack("=2d", 6, 8)
    source, output = root / "large-point-clip.tif", root / "large-point-clip-result.tif"
    original = operation_grid(source, 4, 1, (1e16, 6, 0, 1, 0, -1), point=True, values=[2, 4, 6, 8])
    assert original.GetGeoTransform() == (1e16, 6, 0, 1, 0, -1)
    reject(cli, "PixelIsPoint tiepoint", "clip", source, output, "--window", "1,0,2,1")
    assert not output.exists()
    print("Grid edges: tiny bilinear weights, Float64 product residual, decimal Max and precise clip publication checked")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--cli", action="append", type=Path)
    parser.add_argument("--java21", type=Path)
    parser.add_argument("--jar", type=Path)
    parser.add_argument("--runtime-lib-dir", type=Path)
    parser.add_argument("--public-cog", action="store_true")
    parser.add_argument("--performance-fixture", type=Path)
    parser.add_argument("--performance-metadata", type=Path)
    parser.add_argument("--performance-codec", choices=("NONE", "DEFLATE", "LZW", "ZSTD"), default="DEFLATE")
    parser.add_argument("--performance-bigtiff", action="store_true")
    args = parser.parse_args()
    gdal.UseExceptions()
    osr.UseExceptions()
    if args.performance_metadata:
        create_metadata_fixture(args.performance_metadata)
        return
    if args.performance_fixture:
        create_performance_fixture(args.performance_fixture, args.performance_codec, args.performance_bigtiff)
        return
    if not args.cli or not args.java21 or not args.jar or not args.runtime_lib_dir:
        parser.error("provide --cli, --java21, --jar and --runtime-lib-dir")
    dependencies = sorted(path for path in args.runtime_lib_dir.glob("*.jar") if path.name != args.jar.name)
    assert dependencies, args.runtime_lib_dir
    classpath = os.pathsep.join(map(str, [args.jar, *dependencies]))
    cli_paths = [cli.resolve() for cli in args.cli]
    print(gdal.VersionInfo("--version"))
    if args.public_cog:
        verify_public_cog(cli_paths, args.java21, classpath)
        return
    with tempfile.TemporaryDirectory() as temp:
        root = Path(temp)
        strips = root / "little-none-strips.tif"
        tiles = root / "big-deflate-tiles.tif"
        legacy = root / "little-old-deflate-strips.tif"
        point = root / "pixel-is-point.tif"
        rotation = root / "rotation.tif"
        matrix = root / "north-up-matrix.tif"
        shifted_scale_z = root / "shifted-scale-z.tif"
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
        create(matrix, [], rotated=True)
        replace_tiff_value(matrix, 34264, 12, "16d", STEP[0], 0, 0, ORIGIN[0],
                           0, STEP[1], 0, ORIGIN[1], 0, 0, 2.5, 750, 0, 0, 0, 1)
        create(shifted_scale_z, [], point=True)
        replace_tiff_value(shifted_scale_z, 33550, 12, "3d", STEP[0], -STEP[1], 2.5)
        replace_tiff_value(shifted_scale_z, 33922, 12, "6d", 0, 0, 3,
                           ORIGIN[0] + STEP[0] / 2, ORIGIN[1] + STEP[1] / 2, 1007.5)
        keys = main_tiff_values(shifted_scale_z, 34735, 3)
        reordered = (*keys[:4], *keys[8:12], *keys[4:8], *keys[12:])
        replace_tiff_value(shifted_scale_z, 34735, 3, f"{len(keys)}H", *reordered)
        malformed.write_bytes(b"II\x2a\x00")
        dataset = gdal.GetDriverByName("GTiff").Create(
            str(sparse), 8192, 8192, 1, gdal.GDT_Float32,
            options=["BIGTIFF=NO", "BLOCKYSIZE=8192", "SPARSE_OK=YES"])
        dataset = None
        for fixture, compression in ((strips, 1), (tiles, 8), (legacy, 32946), (point, 1), (matrix, 1)):
            verify(cli_paths, args.java21, classpath, fixture, compression)
        for cli in cli_paths:
            reject(cli, "34264", "info", rotation)
            reject(cli, "Truncated TIFF", "info", malformed)
            reject(cli, "Window", "sample", strips, "--col", WIDTH, "--row", "0")
            reject(cli, "Usage:", "stats", strips, "--window", "0,1,2")
            stats = properties(subprocess.check_output([cli, "stats", sparse, "--window", "0,0,8192,8192"],
                                                       text=True, env={**os.environ, "JAVA_OPTS": "-Xmx16m"}))
            assert int(stats["samples"]) == 8192**2 and float(stats["mean"]) == 0
        print(f"{len(cli_paths)} CLI(s): negative checks and sparse input")
        verify_variants(root, cli_paths, args.java21, classpath)
        verify_sparse_bigtiff(root, cli_paths, args.java21, classpath)
        verify_short_tile_offset(root, cli_paths, args.java21, classpath)
        verify_metadata_and_crs(root, cli_paths, args.java21, classpath)
        verify_cog(root, cli_paths, args.java21, classpath)
        verify_https(root, cli_paths, args.java21, classpath)
        producers = (*cli_paths, [args.java21, "-cp", classpath, JAVA_SOURCE])
        verify_overview_validity(root, producers)
        verify_stats(root, cli_paths)
        verify_vertical(root, producers)
        verify_band_roles(root, producers)
        verify_geographic(root, producers)
        verify_writer(root, cli_paths, args.java21, classpath)
        verify_masks(root, cli_paths)
        verify_mosaic(root, producers)
        verify_operations(root, cli_paths, args.java21, classpath)
        verify_calc(root, producers)
        verify_focal(root, cli_paths)
        verify_jpeg(root, producers)


if __name__ == "__main__":
    main()
