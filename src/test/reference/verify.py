#!/usr/bin/env python3
"""Compare the actual CLI and Java 21 library JAR with small GDAL-generated GeoTIFFs."""

import argparse
import math
import os
import random
import struct
import subprocess
import sys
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
        ("Float64", "d", gdal.GDT_Float64, 2, "DEFLATE", 3, True, False, "BIG", False, "MINISBLACK", None),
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
            with path.open("r+b") as file:
                file.seek(offset)
                file.write(b"\0")
            for cli in cli_paths:
                reject(cli, "Invalid ZSTD TIFF block", "sample", path, "--col", 0, "--row", 0)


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
        reject(cli, "Internal TIFF masks", "info", masked)
    print(f"{path.name}: GDAL band metadata, typed NoData, raw values, CRS comparisons and internal-mask rejection")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--cli", action="append", type=Path)
    parser.add_argument("--java21", type=Path)
    parser.add_argument("--jar", type=Path)
    parser.add_argument("--runtime-lib-dir", type=Path)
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
    with tempfile.TemporaryDirectory() as temp:
        root = Path(temp)
        strips = root / "little-none-strips.tif"
        tiles = root / "big-deflate-tiles.tif"
        legacy = root / "little-old-deflate-strips.tif"
        point = root / "pixel-is-point.tif"
        rotation = root / "rotation.tif"
        matrix = root / "north-up-matrix.tif"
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
                           0, STEP[1], 0, ORIGIN[1], 0, 0, 1, 0, 0, 0, 0, 1)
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
            reject(cli, "Invalid TIFF range", "stats", sparse, "--window", "0,0,8192,8192",
                   env={**os.environ, "JAVA_OPTS": "-Xmx16m"})
        print(f"{len(cli_paths)} CLI(s): five negative exit-code and error checks each")
        verify_variants(root, cli_paths, args.java21, classpath)
        verify_sparse_bigtiff(root, cli_paths, args.java21, classpath)
        verify_short_tile_offset(root, cli_paths, args.java21, classpath)
        verify_metadata_and_crs(root, cli_paths, args.java21, classpath)


if __name__ == "__main__":
    main()
